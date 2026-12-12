package net.linlan.dsh.plugin.connectors.notion;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import net.linlan.dsh.domain.connector.ConnectorAccountException;
import net.linlan.dsh.domain.connector.ConnectorConnection;
import net.linlan.dsh.domain.connector.ConnectorTokenGrant;
import net.linlan.dsh.domain.connector.IConnectorAccountPort;
import net.linlan.dsh.plugin.connectors.oauth.OAuth2Support;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/**
 * Notion 连接器账号提供方：OAuth2 授权码流程。
 * <p>{@code connect()} 返回授权地址；回调由统一 {@code completeAuthorization(code, state)} 换取
 * access_token。Notion access_token 不携带 expires_in / refresh_token，到期需重新授权；
 * 可选远端吊销在 disconnect 时执行。
 */
public final class NotionAccountProvider implements IConnectorAccountPort {

    public static final String CONNECTOR_ID = "notion";
    public static final String DEFAULT_REDIRECT_URI =
            "http://localhost:8080/api/harness/connectors/accounts/notion/oauth/callback";

    private final String clientId;
    private final String clientSecret;
    private final String redirectUri;
    private final String authorizeEndpoint;
    private final String tokenEndpoint;
    private final String revokeEndpoint;
    private final TokenClient tokenClient;
    private final AuthorizeUrlBuilder authorizeUrlBuilder;
    private final RevokeClient revokeClient;
    private final StateGenerator stateGenerator;
    private final Clock clock;

    public NotionAccountProvider(NotionConfig config) {
        this(config.clientId(), config.clientSecret(),
                config.redirectUri() == null ? DEFAULT_REDIRECT_URI : config.redirectUri(),
                config.authorizeEndpoint(), config.tokenEndpoint(), config.revokeEndpoint(),
                new JdkHttpTokenClient(config.tokenEndpoint(), config.clientId(), config.clientSecret()),
                new JdkHttpRevokeClient(config.revokeEndpoint()),
                OAuth2Support::secureState, Clock.systemUTC());
    }

    /** 测试用：注入可替换的 HTTP 客户端与固定时钟。 */
    NotionAccountProvider(String clientId, String clientSecret, String redirectUri,
                          String authorizeEndpoint, String tokenEndpoint, String revokeEndpoint,
                          TokenClient tokenClient, RevokeClient revokeClient,
                          StateGenerator stateGenerator, Clock clock) {
        this.clientId = clientId;
        this.clientSecret = clientSecret;
        this.redirectUri = redirectUri;
        this.authorizeEndpoint = authorizeEndpoint;
        this.tokenEndpoint = tokenEndpoint;
        this.revokeEndpoint = revokeEndpoint;
        this.tokenClient = tokenClient;
        this.authorizeUrlBuilder = (redirect, state) -> OAuth2Support.authorizeUrl(
                authorizeEndpoint, clientId, redirect, state, "owner=user");
        this.revokeClient = revokeClient;
        this.stateGenerator = stateGenerator;
        this.clock = clock;
    }

    @Override
    public String connectorId() {
        return CONNECTOR_ID;
    }

    @Override
    public ConnectorConnection connect() {
        requireCredentials();
        String state = stateGenerator.generate();
        String url = authorizeUrlBuilder.build(redirectUri, state);
        return ConnectorConnection.authorizationRequired(url, state);
    }

    @Override
    public ConnectorConnection completeAuthorization(String code, String state) {
        requireCredentials();
        if (code == null || code.isBlank()) {
            throw new ConnectorAccountException("NOTION_AUTHORIZATION_CODE_REQUIRED",
                    "Notion 授权码缺失", false);
        }
        try {
            Token token = tokenClient.exchange(code, redirectUri);
            Instant expiresAt = token.expiresInSeconds() <= 0 ? null
                    : clock.instant().plusSeconds(token.expiresInSeconds());
            return ConnectorConnection.authorized(
                    new ConnectorTokenGrant(token.accessToken(), token.refreshToken(), expiresAt));
        } catch (ConnectorAccountException e) {
            throw e;
        } catch (Exception e) {
            throw new ConnectorAccountException("NOTION_TOKEN_FETCH_FAILED",
                    "换取 Notion 令牌失败: " + safeMessage(e), true, e);
        }
    }

    @Override
    public ConnectorConnection refresh(ConnectorTokenGrant current) {
        requireCredentials();
        if (current == null || current.refreshToken() == null || current.refreshToken().isBlank()) {
            throw new ConnectorAccountException("REFRESH_UNSUPPORTED",
                    "Notion 未返回 refresh_token，请重新授权", false);
        }
        try {
            Token token = tokenClient.refresh(current.refreshToken());
            Instant expiresAt = token.expiresInSeconds() <= 0 ? null
                    : clock.instant().plusSeconds(token.expiresInSeconds());
            String refreshToken = isBlank(token.refreshToken()) ? current.refreshToken() : token.refreshToken();
            return ConnectorConnection.authorized(
                    new ConnectorTokenGrant(token.accessToken(), refreshToken, expiresAt));
        } catch (ConnectorAccountException e) {
            throw e;
        } catch (Exception e) {
            throw new ConnectorAccountException("NOTION_TOKEN_REFRESH_FAILED",
                    "刷新 Notion 令牌失败: " + safeMessage(e), true, e);
        }
    }

    @Override
    public void disconnect(ConnectorTokenGrant current) {
        if (current == null || revokeClient == null) {
            return;
        }
        try {
            revokeClient.revoke(current.accessToken());
        } catch (Exception ignored) {
            // 本地密文缓存无论远端吊销结果如何都会清理，远端失败不阻断登出。
        }
    }

    private void requireCredentials() {
        if (isBlank(clientId) || isBlank(clientSecret)) {
            throw new ConnectorAccountException("NOTION_CREDENTIALS_REQUIRED",
                    "Notion clientId/clientSecret 未配置，无法连接", false);
        }
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    private static String safeMessage(Throwable e) {
        String m = e.getMessage();
        return m == null ? e.getClass().getSimpleName() : m;
    }

    record Token(String accessToken, String refreshToken, long expiresInSeconds) {
    }

    /** 可替换的令牌交换/刷新，便于测试注入假实现。 */
    @FunctionalInterface
    interface TokenClient {
        Token exchange(String code, String redirectUri) throws Exception;

        default Token refresh(String refreshToken) throws Exception {
            throw new ConnectorAccountException("REFRESH_UNSUPPORTED", "该连接器不支持令牌刷新", false);
        }
    }

    /** 可替换的授权地址构建。 */
    @FunctionalInterface
    interface AuthorizeUrlBuilder {
        String build(String redirectUri, String state);
    }

    /** 可替换的远端吊销。 */
    @FunctionalInterface
    interface RevokeClient {
        void revoke(String accessToken) throws Exception;
    }

    /** 可替换的 state 生成。 */
    @FunctionalInterface
    interface StateGenerator {
        String generate();
    }

    /** 基于 JDK HttpClient 的令牌交换实现；不引入第三方 HTTP 依赖。 */
    static final class JdkHttpTokenClient implements TokenClient {
        private static final ObjectMapper MAPPER = new ObjectMapper();
        private final String endpoint;
        private final String clientId;
        private final String clientSecret;
        private final HttpClient httpClient;

        JdkHttpTokenClient(String endpoint, String clientId, String clientSecret) {
            this(endpoint, clientId, clientSecret,
                    HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build());
        }

        JdkHttpTokenClient(String endpoint, String clientId, String clientSecret, HttpClient httpClient) {
            this.endpoint = endpoint;
            this.clientId = clientId;
            this.clientSecret = clientSecret;
            this.httpClient = httpClient;
        }

        @Override
        public Token exchange(String code, String redirectUri) throws IOException, InterruptedException {
            return post(OAuth2Support.formBody(
                    "grant_type", "authorization_code",
                    "code", code,
                    "redirect_uri", redirectUri));
        }

        @Override
        public Token refresh(String refreshToken) throws IOException, InterruptedException {
            return post(OAuth2Support.formBody(
                    "grant_type", "refresh_token",
                    "refresh_token", refreshToken));
        }

        private Token post(String body) throws IOException, InterruptedException {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(endpoint))
                    .timeout(Duration.ofSeconds(10))
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .header("Authorization", OAuth2Support.basicAuth(clientId, clientSecret))
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new ConnectorAccountException("NOTION_TOKEN_REJECTED",
                        "Notion 拒绝颁发令牌: HTTP " + response.statusCode() + " " + response.body(),
                        retryableStatus(response.statusCode()));
            }
            JsonNode root = MAPPER.readTree(response.body());
            String token = root.path("access_token").asText(null);
            if (isBlank(token)) {
                throw new ConnectorAccountException("NOTION_TOKEN_REJECTED",
                        "Notion 令牌响应缺少 access_token", false);
            }
            return new Token(token,
                    root.path("refresh_token").asText(null),
                    root.path("expires_in").asLong(0));
        }

        private static boolean retryableStatus(int statusCode) {
            return statusCode >= 500 || statusCode == 429;
        }
    }

    /** 基于 JDK HttpClient 的远端吊销实现。 */
    static final class JdkHttpRevokeClient implements RevokeClient {
        private final String endpoint;
        private final HttpClient httpClient;

        JdkHttpRevokeClient(String endpoint) {
            this(endpoint, HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build());
        }

        JdkHttpRevokeClient(String endpoint, HttpClient httpClient) {
            this.endpoint = endpoint;
            this.httpClient = httpClient;
        }

        @Override
        public void revoke(String accessToken) throws IOException, InterruptedException {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(endpoint + "/" + OAuth2Support.enc(accessToken)))
                    .timeout(Duration.ofSeconds(8))
                    .header("Authorization", "Bearer " + accessToken)
                    .DELETE()
                    .build();
            httpClient.send(request, HttpResponse.BodyHandlers.discarding());
        }
    }
}
