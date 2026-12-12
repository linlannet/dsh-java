package net.linlan.dsh.plugin.connectors.linear;

import net.linlan.dsh.domain.spi.PluginContext;

/** Linear 连接器配置：OAuth 客户端凭据与回调地址；缺失时回退环境变量便于冒烟。 */
public record LinearConfig(String clientId, String clientSecret, String redirectUri,
                           String authorizeEndpoint, String tokenEndpoint) {

    public static final String DEFAULT_AUTHORIZE_ENDPOINT = "https://linear.app/oauth/authorize";
    public static final String DEFAULT_TOKEN_ENDPOINT = "https://api.linear.app/oauth/token";
    public static final String DEFAULT_SCOPE = "read";

    public static LinearConfig from(PluginContext context) {
        String clientId = firstNonBlank(context.getConfig("linear.clientId")
                .orElseGet(() -> firstNonBlank(System.getenv("DSH_LINEAR_CLIENT_ID"))));
        String clientSecret = firstNonBlank(context.getConfig("linear.clientSecret")
                .orElseGet(() -> firstNonBlank(System.getenv("DSH_LINEAR_CLIENT_SECRET"))));
        String redirectUri = firstNonBlank(context.getConfig("linear.redirectUri")
                .orElseGet(() -> firstNonBlank(System.getenv("DSH_LINEAR_REDIRECT_URI"))));
        String authorize = context.getConfig("linear.authorizeEndpoint")
                .orElse(DEFAULT_AUTHORIZE_ENDPOINT);
        String token = context.getConfig("linear.tokenEndpoint")
                .orElse(DEFAULT_TOKEN_ENDPOINT);
        return new LinearConfig(clientId, clientSecret, redirectUri, authorize, token);
    }

    public boolean hasCredentials() {
        return clientId != null && !clientId.isBlank()
                && clientSecret != null && !clientSecret.isBlank();
    }

    private static String firstNonBlank(String candidate) {
        return candidate == null || candidate.isBlank() ? null : candidate;
    }
}
