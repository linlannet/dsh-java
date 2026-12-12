package net.linlan.dsh.plugin.connectors.linear;

import com.sun.net.httpserver.HttpServer;
import net.linlan.dsh.domain.connector.ConnectorAccountException;
import net.linlan.dsh.domain.connector.ConnectorConnection;
import net.linlan.dsh.domain.connector.ConnectorTokenGrant;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LinearAccountProviderTest {

    private static final Clock FIXED = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);
    private static final String REDIRECT = "http://localhost/cb";

    private LinearAccountProvider provider() {
        return new LinearAccountProvider("cid", "secret", REDIRECT,
                "https://linear.app/oauth/authorize",
                "https://api.linear.app/oauth/token",
                "read",
                (code, redirectUri) -> new LinearAccountProvider.Token("t-abc", null, 0),
                () -> "state-1", FIXED);
    }

    @Test
    void connectReturnsAuthorizationUrlWithScope() {
        LinearAccountProvider provider = provider();

        ConnectorConnection conn = provider.connect();

        assertTrue(conn.authorizationRequired());
        assertEquals("state-1", conn.authorizationState());
        assertTrue(conn.authorizationUrl().startsWith("https://linear.app/oauth/authorize"));
        assertTrue(conn.authorizationUrl().contains("client_id=cid"));
        assertTrue(conn.authorizationUrl().contains("scope=read"));
        assertTrue(conn.authorizationUrl().contains("state=state-1"));
    }

    @Test
    void missingCredentialsRejected() {
        LinearAccountProvider provider = new LinearAccountProvider("", null, REDIRECT,
                null, null, "read",
                (code, redirectUri) -> null, () -> "s", FIXED);

        ConnectorAccountException ex = assertThrows(ConnectorAccountException.class, provider::connect);
        assertEquals("LINEAR_CREDENTIALS_REQUIRED", ex.errorCode());
        assertFalse(ex.retryable());
    }

    @Test
    void completeAuthorizationExchangesCode() {
        AtomicReference<String> codeReceived = new AtomicReference<>();
        LinearAccountProvider provider = new LinearAccountProvider("cid", "secret", REDIRECT,
                null, null, "read",
                (code, redirectUri) -> {
                    codeReceived.set(code);
                    return new LinearAccountProvider.Token("t-xyz", null, 7200);
                }, () -> "s", FIXED);

        ConnectorConnection conn = provider.completeAuthorization("code-1", "state-1");

        assertFalse(conn.authorizationRequired());
        assertEquals("t-xyz", conn.tokenGrant().accessToken());
        assertEquals(Instant.parse("2026-01-01T02:00:00Z"), conn.tokenGrant().expiresAt());
        assertEquals("code-1", codeReceived.get());
    }

    @Test
    void blankCodeRejected() {
        ConnectorAccountException ex = assertThrows(ConnectorAccountException.class,
                () -> provider().completeAuthorization("", "state"));
        assertEquals("LINEAR_AUTHORIZATION_CODE_REQUIRED", ex.errorCode());
        assertFalse(ex.retryable());
    }

    @Test
    void clientExceptionMappedToFetchFailed() {
        LinearAccountProvider provider = new LinearAccountProvider("cid", "secret", REDIRECT,
                null, null, "read",
                (code, redirectUri) -> { throw new RuntimeException("boom"); },
                () -> "s", FIXED);

        ConnectorAccountException ex = assertThrows(ConnectorAccountException.class,
                () -> provider.completeAuthorization("code", "state"));
        assertEquals("LINEAR_TOKEN_FETCH_FAILED", ex.errorCode());
        assertTrue(ex.retryable());
    }

    @Test
    void refreshWithoutRefreshTokenIsRejected() {
        LinearAccountProvider provider = new LinearAccountProvider("cid", "secret", REDIRECT,
                null, null, "read",
                (code, redirectUri) -> new LinearAccountProvider.Token("t", null, 0),
                () -> "s", FIXED);

        ConnectorAccountException ex = assertThrows(ConnectorAccountException.class,
                () -> provider.refresh(new ConnectorTokenGrant("old", null, null)));

        assertEquals("REFRESH_UNSUPPORTED", ex.errorCode());
    }

    @Test
    void refreshRotatesTokenAndKeepsExistingRefreshToken() {
        LinearAccountProvider provider = new LinearAccountProvider("cid", "secret", REDIRECT,
                null, null, "read",
                new LinearAccountProvider.TokenClient() {
                    @Override
                    public LinearAccountProvider.Token exchange(String code, String redirectUri) {
                        return new LinearAccountProvider.Token("t", null, 0);
                    }

                    @Override
                    public LinearAccountProvider.Token refresh(String refreshToken) {
                        assertEquals("r-old", refreshToken);
                        return new LinearAccountProvider.Token("t-new", "r-new", 3600);
                    }
                },
                () -> "s", FIXED);

        ConnectorConnection conn = provider.refresh(new ConnectorTokenGrant("old", "r-old", null));

        assertFalse(conn.authorizationRequired());
        assertEquals("t-new", conn.tokenGrant().accessToken());
        assertEquals("r-new", conn.tokenGrant().refreshToken());
        assertEquals(Instant.parse("2026-01-01T01:00:00Z"), conn.tokenGrant().expiresAt());
    }

    @Test
    void refreshMapsUnexpectedFailure() {
        LinearAccountProvider provider = new LinearAccountProvider("cid", "secret", REDIRECT,
                null, null, "read",
                new LinearAccountProvider.TokenClient() {
                    @Override
                    public LinearAccountProvider.Token exchange(String code, String redirectUri) {
                        return new LinearAccountProvider.Token("t", null, 0);
                    }

                    @Override
                    public LinearAccountProvider.Token refresh(String refreshToken) {
                        throw new IllegalStateException("boom");
                    }
                },
                () -> "s", FIXED);

        ConnectorAccountException ex = assertThrows(ConnectorAccountException.class,
                () -> provider.refresh(new ConnectorTokenGrant("old", "r", null)));

        assertEquals("LINEAR_TOKEN_REFRESH_FAILED", ex.errorCode());
        assertTrue(ex.retryable());
    }

    @Test
    void jdkClientRefreshSendsRefreshTokenGrant() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        AtomicReference<String> body = new AtomicReference<>();
        server.createContext("/token", exchange -> {
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] resp = "{\"access_token\":\"t-new\",\"refresh_token\":\"r-new\",\"expires_in\":3600}"
                    .getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, resp.length);
            exchange.getResponseBody().write(resp);
            exchange.close();
        });
        server.start();
        try {
            String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/token";
            var client = new LinearAccountProvider.JdkHttpTokenClient(url, "cid", "secret");

            var token = client.refresh("r-old");

            assertEquals("t-new", token.accessToken());
            assertEquals("r-new", token.refreshToken());
            assertTrue(body.get().contains("grant_type=refresh_token"));
            assertTrue(body.get().contains("refresh_token=r-old"));
            assertTrue(body.get().contains("client_id=cid"));
            assertTrue(body.get().contains("client_secret=secret"));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void jdkClientSendsFormWithCredentials() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        AtomicReference<String> body = new AtomicReference<>();
        server.createContext("/token", exchange -> {
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] resp = "{\"access_token\":\"t-real\",\"token_type\":\"Bearer\",\"expires_in\":3600}"
                    .getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, resp.length);
            exchange.getResponseBody().write(resp);
            exchange.close();
        });
        server.start();
        try {
            String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/token";
            LinearAccountProvider.JdkHttpTokenClient client =
                    new LinearAccountProvider.JdkHttpTokenClient(url, "cid", "secret");

            LinearAccountProvider.Token token = client.exchange("code-1", REDIRECT);

            assertEquals("t-real", token.accessToken());
            assertEquals(3600, token.expiresInSeconds());
            assertNull(token.refreshToken());
            assertTrue(body.get().contains("client_id=cid"));
            assertTrue(body.get().contains("client_secret=secret"));
            assertTrue(body.get().contains("grant_type=authorization_code"));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void jdkClientMapsNon2xxToRejected() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/token", exchange -> {
            byte[] resp = "{\"error\":\"invalid_grant\"}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(400, resp.length);
            exchange.getResponseBody().write(resp);
            exchange.close();
        });
        server.start();
        try {
            String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/token";
            LinearAccountProvider.JdkHttpTokenClient client =
                    new LinearAccountProvider.JdkHttpTokenClient(url, "cid", "secret");

            ConnectorAccountException ex =
                    assertThrows(ConnectorAccountException.class, () -> client.exchange("c", REDIRECT));
            assertEquals("LINEAR_TOKEN_REJECTED", ex.errorCode());
            assertFalse(ex.retryable());
        } finally {
            server.stop(0);
        }
    }
}
