package net.linlan.dsh.infrastructure.adapter.connector;

import net.linlan.dsh.domain.connector.ConnectorAccountService;
import net.linlan.dsh.domain.connector.ConnectorAccountState;
import net.linlan.dsh.domain.connector.ConnectorAccountStatus;
import net.linlan.dsh.domain.connector.ConnectorTokenGrant;
import net.linlan.dsh.domain.connector.IConnectorTokenCache;
import net.linlan.dsh.domain.tool.mcp.McpServerConfig;
import net.linlan.dsh.infrastructure.adapter.extension.McpRuntime;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ConnectorMcpBridgeTest {

    @Test
    void registersMcpToolsWithBearerHeaderWhenConnected() {
        McpRuntime runtime = mock(McpRuntime.class);
        when(runtime.connect(any(McpServerConfig.class))).thenReturn(3);
        IConnectorTokenCache cache = tokenCache("notion", "access-token");
        ConnectorAccountService service = mock(ConnectorAccountService.class);
        ConnectorMcpBridge bridge = new ConnectorMcpBridge(runtime, cache, service);

        bridge.start();
        emit(service, status("notion", ConnectorAccountState.CONNECTED));

        ArgumentCaptor<McpServerConfig> captor = ArgumentCaptor.forClass(McpServerConfig.class);
        verify(runtime).connect(captor.capture());
        McpServerConfig config = captor.getValue();
        assertEquals("notion", config.name());
        assertEquals("https://mcp.notion.com/mcp", config.url());
        assertEquals("Bearer access-token", config.headers().get("Authorization"));
        assertEquals(Set.of("notion"), bridge.connectedConnectors());
    }

    @Test
    void disconnectsToolsWhenAccountIsDisconnected() {
        McpRuntime runtime = mock(McpRuntime.class);
        when(runtime.connect(any(McpServerConfig.class))).thenReturn(2);
        IConnectorTokenCache cache = tokenCache("linear", "tok");
        ConnectorAccountService service = mock(ConnectorAccountService.class);
        ConnectorMcpBridge bridge = new ConnectorMcpBridge(runtime, cache, service);

        bridge.start();
        emit(service, status("linear", ConnectorAccountState.CONNECTED));
        emit(service, status("linear", ConnectorAccountState.DISCONNECTED));

        verify(runtime).disconnect("linear");
        assertTrue(bridge.connectedConnectors().isEmpty());
    }

    @Test
    void skipsServerWhenNoTokenPresent() {
        McpRuntime runtime = mock(McpRuntime.class);
        IConnectorTokenCache cache = mock(IConnectorTokenCache.class);
        when(cache.find("notion")).thenReturn(Optional.empty());
        ConnectorAccountService service = mock(ConnectorAccountService.class);
        ConnectorMcpBridge bridge = new ConnectorMcpBridge(runtime, cache, service);

        bridge.start();
        emit(service, status("notion", ConnectorAccountState.CONNECTED));

        verify(runtime, never()).connect(any());
        assertTrue(bridge.connectedConnectors().isEmpty());
    }

    @Test
    void restoresConnectedAccountsOnStart() {
        McpRuntime runtime = mock(McpRuntime.class);
        when(runtime.connect(any(McpServerConfig.class))).thenReturn(1);
        IConnectorTokenCache cache = tokenCache("linear", "restored");
        ConnectorAccountService service = mock(ConnectorAccountService.class);
        ConnectorMcpBridge bridge = new ConnectorMcpBridge(runtime, cache, service);

        bridge.start();

        verify(runtime).connect(any(McpServerConfig.class));
        assertEquals(Set.of("linear"), bridge.connectedConnectors());
    }

    @Test
    void connectionFailureDoesNotMarkConnectorAsConnected() {
        McpRuntime runtime = mock(McpRuntime.class);
        doThrow(new IllegalStateException("network")).when(runtime).connect(any(McpServerConfig.class));
        IConnectorTokenCache cache = tokenCache("notion", "tok");
        ConnectorAccountService service = mock(ConnectorAccountService.class);
        ConnectorMcpBridge bridge = new ConnectorMcpBridge(runtime, cache, service);

        bridge.start();
        emit(service, status("notion", ConnectorAccountState.CONNECTED));

        assertFalse(bridge.connectedConnectors().contains("notion"));
        verify(runtime, never()).disconnect(any());
    }

    private static ConnectorAccountStatus status(String connectorId, ConnectorAccountState state) {
        return new ConnectorAccountStatus(connectorId, state, null, null, Instant.now(), null);
    }

    private static void emit(ConnectorAccountService service, ConnectorAccountStatus status) {
        ArgumentCaptor<java.util.function.Consumer<ConnectorAccountStatus>> captor =
                ArgumentCaptor.forClass(java.util.function.Consumer.class);
        verify(service).addStatusListener(captor.capture());
        captor.getValue().accept(status);
    }

    private static IConnectorTokenCache tokenCache(String connectorId, String accessToken) {
        IConnectorTokenCache cache = mock(IConnectorTokenCache.class);
        when(cache.find(connectorId)).thenReturn(Optional.of(
                new ConnectorTokenGrant(accessToken, "refresh", Instant.now().plusSeconds(3600))));
        return cache;
    }
}
