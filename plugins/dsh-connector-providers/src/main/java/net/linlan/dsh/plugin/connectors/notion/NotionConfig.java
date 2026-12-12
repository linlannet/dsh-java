package net.linlan.dsh.plugin.connectors.notion;

import net.linlan.dsh.domain.spi.PluginContext;

/** Notion 连接器配置：OAuth 客户端凭据与回调地址；缺失时回退环境变量便于冒烟。 */
public record NotionConfig(String clientId, String clientSecret, String redirectUri,
                           String authorizeEndpoint, String tokenEndpoint, String revokeEndpoint) {

    public static final String DEFAULT_AUTHORIZE_ENDPOINT = "https://api.notion.com/v1/oauth/authorize";
    public static final String DEFAULT_TOKEN_ENDPOINT = "https://api.notion.com/v1/oauth/token";
    public static final String DEFAULT_REVOKE_ENDPOINT = "https://api.notion.com/v1/oauth/tokens";

    public static NotionConfig from(PluginContext context) {
        String clientId = firstNonBlank(context.getConfig("notion.clientId")
                .orElseGet(() -> firstNonBlank(System.getenv("DSH_NOTION_CLIENT_ID"))));
        String clientSecret = firstNonBlank(context.getConfig("notion.clientSecret")
                .orElseGet(() -> firstNonBlank(System.getenv("DSH_NOTION_CLIENT_SECRET"))));
        String redirectUri = firstNonBlank(context.getConfig("notion.redirectUri")
                .orElseGet(() -> firstNonBlank(System.getenv("DSH_NOTION_REDIRECT_URI"))));
        String authorize = context.getConfig("notion.authorizeEndpoint")
                .orElse(DEFAULT_AUTHORIZE_ENDPOINT);
        String token = context.getConfig("notion.tokenEndpoint")
                .orElse(DEFAULT_TOKEN_ENDPOINT);
        String revoke = context.getConfig("notion.revokeEndpoint")
                .orElse(DEFAULT_REVOKE_ENDPOINT);
        return new NotionConfig(clientId, clientSecret, redirectUri, authorize, token, revoke);
    }

    public boolean hasCredentials() {
        return clientId != null && !clientId.isBlank()
                && clientSecret != null && !clientSecret.isBlank();
    }

    private static String firstNonBlank(String candidate) {
        return candidate == null || candidate.isBlank() ? null : candidate;
    }
}
