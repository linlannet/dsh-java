package net.linlan.dsh.infrastructure.adapter.connector;

import net.linlan.dsh.domain.connector.ConnectorAccountService;
import net.linlan.dsh.domain.connector.ConnectorAccountState;
import net.linlan.dsh.domain.connector.ConnectorAccountStatus;
import net.linlan.dsh.domain.connector.ConnectorTokenGrant;
import net.linlan.dsh.domain.connector.IConnectorTokenCache;
import net.linlan.dsh.domain.tool.mcp.McpServerConfig;
import net.linlan.dsh.infrastructure.adapter.extension.McpRuntime;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 连接器账号 → hosted MCP 工具目录桥接器。
 *
 * <p>账号变为 CONNECTED 时从加密令牌缓存取出接入令牌，以 {@code Authorization: Bearer}
 * 连接 hosted MCP server，并把远端工具注册进共享 {@link net.linlan.dsh.domain.tool.adapter.ToolRegistry}；
 * 断开或刷新失败时撤销该 server 的工具。令牌只进入 HTTP 请求头，不写入状态 DTO 或日志。</p>
 */
public final class ConnectorMcpBridge {

    private static final Logger log = LoggerFactory.getLogger(ConnectorMcpBridge.class);

    /** 支持 hosted MCP 的连接器及其端点；当前仅 Notion / Linear。 */
    private static final Map<String, String> MCP_ENDPOINTS = Map.of(
            "notion", "https://mcp.notion.com/mcp",
            "linear", "https://mcp.linear.app/mcp");

    private final McpRuntime mcpRuntime;
    private final IConnectorTokenCache tokenCache;
    private final ConnectorAccountService accountService;
    private final Map<String, String> connectedTokens = new ConcurrentHashMap<>();
    private final Set<String> supported;

    public ConnectorMcpBridge(McpRuntime mcpRuntime, IConnectorTokenCache tokenCache,
                              ConnectorAccountService accountService) {
        this(mcpRuntime, tokenCache, accountService, MCP_ENDPOINTS.keySet());
    }

    /** 测试用：可注入受支持的 connectorId 集合。 */
    public ConnectorMcpBridge(McpRuntime mcpRuntime, IConnectorTokenCache tokenCache,
                              ConnectorAccountService accountService, Set<String> supported) {
        this.mcpRuntime = mcpRuntime;
        this.tokenCache = tokenCache;
        this.accountService = accountService;
        this.supported = Set.copyOf(supported);
    }

    /** 注册状态监听并恢复已连接账号（供应用启动调用）。 */
    public void start() {
        accountService.addStatusListener(this::onStatus);
        for (String connectorId : supported) {
            Optional<ConnectorTokenGrant> grant;
            try {
                grant = tokenCache.find(connectorId);
            } catch (RuntimeException exception) {
                log.warn("[connector-mcp] 令牌缓存不可用，跳过 {} 的 MCP 恢复", connectorId);
                continue;
            }
            if (grant.isPresent()) {
                connect(connectorId, grant.get());
            }
        }
    }

    private void onStatus(ConnectorAccountStatus status) {
        if (!supported.contains(status.connectorId())) {
            return;
        }
        if (status.state() == ConnectorAccountState.CONNECTED) {
            Optional<ConnectorTokenGrant> grant;
            try {
                grant = tokenCache.find(status.connectorId());
            } catch (RuntimeException exception) {
                log.warn("[connector-mcp] 令牌缓存不可用，跳过 {} 的 MCP 注册", status.connectorId());
                return;
            }
            grant.ifPresentOrElse(
                    token -> connect(status.connectorId(), token),
                    () -> disconnect(status.connectorId()));
        } else if (status.state() == ConnectorAccountState.DISCONNECTED
                || status.state() == ConnectorAccountState.EXPIRED
                || status.state() == ConnectorAccountState.ERROR) {
            disconnect(status.connectorId());
        }
    }

    private void connect(String connectorId, ConnectorTokenGrant grant) {
        String endpoint = MCP_ENDPOINTS.get(connectorId);
        if (endpoint == null) {
            return;
        }
        if (grant.accessToken().equals(connectedTokens.get(connectorId))) {
            return;
        }
        McpServerConfig config = new McpServerConfig(
                connectorId, null, List.of(), Map.of(), null,
                "streamable-http", endpoint,
                Map.of("Authorization", "Bearer " + grant.accessToken()));
        try {
            int tools = mcpRuntime.connect(config);
            connectedTokens.put(connectorId, grant.accessToken());
            log.info("[connector-mcp] {} 已注册 {} 个工具", connectorId, tools);
        } catch (RuntimeException exception) {
            connectedTokens.remove(connectorId);
            log.warn("[connector-mcp] {} 的 MCP 工具注册失败，账号状态不受影响: {}",
                    connectorId, exception.getMessage());
        }
    }

    private void disconnect(String connectorId) {
        if (!connectedTokens.containsKey(connectorId)) {
            return;
        }
        try {
            mcpRuntime.disconnect(connectorId);
            log.info("[connector-mcp] {} 的工具已撤销", connectorId);
        } catch (RuntimeException exception) {
            log.warn("[connector-mcp] {} 的 MCP 工具撤销失败: {}", connectorId, exception.getMessage());
        } finally {
            connectedTokens.remove(connectorId);
        }
    }

    /** 当前桥接成功的连接器（供诊断与测试）。 */
    public Set<String> connectedConnectors() {
        return Set.copyOf(connectedTokens.keySet());
    }
}
