package net.linlan.dsh.plugin.connectors.linear;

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
 * Linear 连接器账号提供方：OAuth2 授权码流程。
 * <p>{@code connect()} 返回授权地址；回调由统一 {@code completeAuthorization(code, state)} 换取
 * access_token。Linear 不提供 refresh_token，到期需重新授权；远端无吊销端点，disconnect 仅清理本地缓存。
 */
public final class LinearAccountProvider implements IConnectorAccountPort {

    public static final String CONNECTOR_ID = "linear";
    public static final String DEFAULT_REDIRECT_URI =
            "http://localhost:8080/api/harness/connectors/accounts/linear/oauth/callback";

    private final String clientId;
    private final String clientSecret;
    private final String redirectUri;
    private final String authorizeEndpoint;
    private final String tokenEndpoint;
    private final String scope;
    private final TokenClient tokenClient;
    private final StateGenerator stateGenerator;
    private final Clock clock;

    public LinearAccountProvider(LinearConfig config) {
        this(config.clientId(), config.clientSecret(),
                config.redirectUri() == null ? DEFAULT_REDIRECT_URI : config.redirectUri(),
                config.authorizeEndpoint(), config.tokenEndpoint(), LinearConfig.DEFAULT_SCOPE,
                new JdkHttpTokenClient(config.tokenEndpoint(), config.clientId(), config.clientSecret()),
                OAuth2Support::secureState, Clock.systemUTC());
    }

    /** 测试用：注入可替换的 HTTP 客户端与固定时钟。 */
    LinearAccountProvider(String clientId, String clientSecret, String redirectUri,
                          String authorizeEndpoint, String tokenEndpoint, String scope,
                          TokenClient tokenClient, StateGenerator stateGenerator, Clock clock) {
        this.clientId = clientId;
        this.clientSecret = clientSecret;
        this.redirectUri = redirectUri;
        this.authorizeEndpoint = authorizeEndpoint;
        this.tokenEndpoint = tokenEndpoint;
        this.scope = scope;
        this.tokenClient = tokenClient;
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
        String url = OAuth2Support.authorizeUrl(
                authorizeEndpoint, clientId, redirectUri, state, "scope=" + OAuth2Support.enc(scope));
        return ConnectorConnection.authorizationRequired(url, state);
    }

    @Override
    public ConnectorConnection completeAuthorization(String code, String state) {
        requireCredentials();
        if (code == null || code.isBlank()) {
            throw new ConnectorAccountException("LINEAR_AUTHORIZATION_CODE_REQUIRED",
                    "Linear 授权码缺失", false);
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
            throw new ConnectorAccountException("LINEAR_TOKEN_FETCH_FAILED",
                    "换取 Linear 令牌失败: " + safeMessage(e), true, e);
        }
    }

    @Override
    public ConnectorConnection refresh(ConnectorTokenGrant current) {
        requireCredentials();
        if (current == null || current.refreshToken() == null || current.refreshToken().isBlank()) {
            throw new ConnectorAccountException("REFRESH_UNSUPPORTED",
                    "Linear 未返回 refresh_token，请重新授权", false);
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
            throw new ConnectorAccountException("LINEAR_TOKEN_REFRESH_FAILED",
                    "刷新 Linear 令牌失败: " + safeMessage(e), true, e);
        }
    }

    private void requireCredentials() {
        if (isBlank(clientId) || isBlank(clientSecret)) {
            throw new ConnectorAccountException("LINEAR_CREDENTIALS_REQUIRED",
                    "Linear clientId/clientSecret 未配置，无法连接", false);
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

    @FunctionalInterface
    interface TokenClient {
        Token exchange(String code, String redirectUri) throws Exception;

        default Token refresh(String refreshToken) throws Exception {
            throw new ConnectorAccountException("REFRESH_UNSUPPORTED", "该连接器不支持令牌刷新", false);
        }
    }

    @FunctionalInterface
    interface StateGenerator {
        String generate();
    }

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
                    "client_id", clientId,
                    "client_secret", clientSecret,
                    "grant_type", "authorization_code",
                    "code", code,
                    "redirect_uri", redirectUri));
        }

        @Override
        public Token refresh(String refreshToken) throws IOException, InterruptedException {
            return post(OAuth2Support.formBody(
                    "client_id", clientId,
                    "client_secret", clientSecret,
                    "grant_type", "refresh_token",
                    "refresh_token", refreshToken));
        }

        private Token post(String body) throws IOException, InterruptedException {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(endpoint))
                    .timeout(Duration.ofSeconds(10))
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new ConnectorAccountException("LINEAR_TOKEN_REJECTED",
                        "Linear 拒绝颁发令牌: HTTP " + response.statusCode() + " " + response.body(),
                        retryableStatus(response.statusCode()));
            }
            JsonNode root = MAPPER.readTree(response.body());
            String token = root.path("access_token").asText(null);
            if (isBlank(token)) {
                throw new ConnectorAccountException("LINEAR_TOKEN_REJECTED",
                        "Linear 令牌响应缺少 access_token", false);
            }
            return new Token(token,
                    root.path("refresh_token").asText(null),
                    root.path("expires_in").asLong(0));
        }

        private static boolean retryableStatus(int statusCode) {
            return statusCode >= 500 || statusCode == 429;
        }
    }
}
