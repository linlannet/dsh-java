package net.linlan.dsh.plugin.connectors.notion;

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
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NotionAccountProviderTest {

    private static final Clock FIXED = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);
    private static final String REDIRECT = "http://localhost/cb";

    private NotionAccountProvider provider() {
        return new NotionAccountProvider("cid", "secret", REDIRECT,
                "https://api.notion.com/v1/oauth/authorize",
                "https://api.notion.com/v1/oauth/token",
                "https://api.notion.com/v1/oauth/tokens",
                (code, redirectUri) -> new NotionAccountProvider.Token("t-abc", null, 0),
                token -> { },
                () -> "state-1", FIXED);
    }

    @Test
    void connectReturnsAuthorizationUrlAndState() {
        NotionAccountProvider provider = provider();

        ConnectorConnection conn = provider.connect();

        assertTrue(conn.authorizationRequired());
        assertEquals("state-1", conn.authorizationState());
        assertTrue(conn.authorizationUrl().startsWith("https://api.notion.com/v1/oauth/authorize"));
        assertTrue(conn.authorizationUrl().contains("client_id=cid"));
        assertTrue(conn.authorizationUrl().contains("response_type=code"));
        assertTrue(conn.authorizationUrl().contains("redirect_uri="));
        assertTrue(conn.authorizationUrl().contains("state=state-1"));
        assertTrue(conn.authorizationUrl().contains("owner=user"));
    }

    @Test
    void missingCredentialsRejectedBeforeBuildingUrl() {
        NotionAccountProvider provider = new NotionAccountProvider("  ", null, REDIRECT,
                null, null, null,
                (code, redirectUri) -> null, token -> { }, () -> "s", FIXED);

        ConnectorAccountException ex = assertThrows(ConnectorAccountException.class, provider::connect);

        assertEquals("NOTION_CREDENTIALS_REQUIRED", ex.errorCode());
        assertFalse(ex.retryable());
    }

    @Test
    void completeAuthorizationExchangesCodeForToken() {
        AtomicReference<String> codeReceived = new AtomicReference<>();
        NotionAccountProvider provider = new NotionAccountProvider("cid", "secret", REDIRECT,
                null, null, null,
                (code, redirectUri) -> {
                    codeReceived.set(code);
                    return new NotionAccountProvider.Token("t-xyz", null, 0);
                }, token -> { }, () -> "s", FIXED);

        ConnectorConnection conn = provider.completeAuthorization("code-1", "state-1");

        assertFalse(conn.authorizationRequired());
        assertEquals("t-xyz", conn.tokenGrant().accessToken());
        assertNull(conn.tokenGrant().expiresAt());
        assertEquals("code-1", codeReceived.get());
    }

    @Test
    void completeAuthorizationBlankCodeRejected() {
        ConnectorAccountException ex = assertThrows(ConnectorAccountException.class,
                () -> provider().completeAuthorization("", "state"));
        assertEquals("NOTION_AUTHORIZATION_CODE_REQUIRED", ex.errorCode());
        assertFalse(ex.retryable());
    }

    @Test
    void clientExceptionMappedToFetchFailed() {
        NotionAccountProvider provider = new NotionAccountProvider("cid", "secret", REDIRECT,
                null, null, null,
                (code, redirectUri) -> { throw new RuntimeException("boom"); },
                token -> { }, () -> "s", FIXED);

        ConnectorAccountException ex = assertThrows(ConnectorAccountException.class,
                () -> provider.completeAuthorization("code", "state"));
        assertEquals("NOTION_TOKEN_FETCH_FAILED", ex.errorCode());
        assertTrue(ex.retryable());
    }

    @Test
    void disconnectInvokesRevokeAndSwallowsFailure() {
        AtomicBoolean revoked = new AtomicBoolean(false);
        NotionAccountProvider provider = new NotionAccountProvider("cid", "secret", REDIRECT,
                null, null, null,
                (code, redirectUri) -> null,
                token -> { revoked.set(true); throw new RuntimeException("network"); },
                () -> "s", FIXED);

        provider.disconnect(new ConnectorTokenGrant("t", null, null));

        assertTrue(revoked.get());
    }

    @Test
    void refreshWithoutRefreshTokenIsRejected() {
        NotionAccountProvider provider = new NotionAccountProvider("cid", "secret", REDIRECT,
                null, null, null,
                (code, redirectUri) -> new NotionAccountProvider.Token("t", null, 0),
                token -> { }, () -> "s", FIXED);

        ConnectorAccountException ex = assertThrows(ConnectorAccountException.class,
                () -> provider.refresh(new ConnectorTokenGrant("old", null, null)));

        assertEquals("REFRESH_UNSUPPORTED", ex.errorCode());
    }

    @Test
    void refreshRotatesTokenAndKeepsExistingRefreshToken() {
        NotionAccountProvider provider = new NotionAccountProvider("cid", "secret", REDIRECT,
                null, null, null,
                new NotionAccountProvider.TokenClient() {
                    @Override
                    public NotionAccountProvider.Token exchange(String code, String redirectUri) {
                        return new NotionAccountProvider.Token("t", null, 0);
                    }

                    @Override
                    public NotionAccountProvider.Token refresh(String refreshToken) {
                        assertEquals("r-old", refreshToken);
                        return new NotionAccountProvider.Token("t-new", null, 3600);
                    }
                },
                token -> { }, () -> "s", FIXED);

        ConnectorConnection conn = provider.refresh(new ConnectorTokenGrant("old", "r-old", null));

        assertFalse(conn.authorizationRequired());
        assertEquals("t-new", conn.tokenGrant().accessToken());
        assertEquals("r-old", conn.tokenGrant().refreshToken());
        assertEquals(Instant.parse("2026-01-01T01:00:00Z"), conn.tokenGrant().expiresAt());
    }

    @Test
    void refreshMapsUnexpectedFailure() {
        NotionAccountProvider provider = new NotionAccountProvider("cid", "secret", REDIRECT,
                null, null, null,
                new NotionAccountProvider.TokenClient() {
                    @Override
                    public NotionAccountProvider.Token exchange(String code, String redirectUri) {
                        return new NotionAccountProvider.Token("t", null, 0);
                    }

                    @Override
                    public NotionAccountProvider.Token refresh(String refreshToken) {
                        throw new IllegalStateException("boom");
                    }
                },
                token -> { }, () -> "s", FIXED);

        ConnectorAccountException ex = assertThrows(ConnectorAccountException.class,
                () -> provider.refresh(new ConnectorTokenGrant("old", "r", null)));

        assertEquals("NOTION_TOKEN_REFRESH_FAILED", ex.errorCode());
        assertTrue(ex.retryable());
    }

    @Test
    void jdkClientRefreshSendsRefreshTokenGrant() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        AtomicReference<String> body = new AtomicReference<>();
        AtomicReference<String> authHeader = new AtomicReference<>();
        server.createContext("/token", exchange -> {
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            authHeader.set(exchange.getRequestHeaders().getFirst("Authorization"));
            byte[] resp = "{\"access_token\":\"t-new\",\"refresh_token\":\"r-new\",\"expires_in\":1800}"
                    .getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, resp.length);
            exchange.getResponseBody().write(resp);
            exchange.close();
        });
        server.start();
        try {
            String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/token";
            var client = new NotionAccountProvider.JdkHttpTokenClient(url, "cid", "secret");

            var token = client.refresh("r-old");

            assertEquals("t-new", token.accessToken());
            assertEquals("r-new", token.refreshToken());
            assertEquals(1800, token.expiresInSeconds());
            assertTrue(body.get().contains("grant_type=refresh_token"));
            assertTrue(body.get().contains("refresh_token=r-old"));
            assertTrue(authHeader.get().startsWith("Basic "));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void jdkClientExchangesCodeWithBasicAuth() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        AtomicReference<String> authHeader = new AtomicReference<>();
        AtomicReference<String> body = new AtomicReference<>();
        server.createContext("/token", exchange -> {
            authHeader.set(exchange.getRequestHeaders().getFirst("Authorization"));
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] resp = "{\"access_token\":\"t-real\",\"workspace_name\":\"ws\"}"
                    .getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, resp.length);
            exchange.getResponseBody().write(resp);
            exchange.close();
        });
        server.start();
        try {
            String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/token";
            NotionAccountProvider.JdkHttpTokenClient client =
                    new NotionAccountProvider.JdkHttpTokenClient(url, "cid", "secret");

            NotionAccountProvider.Token token = client.exchange("code-1", REDIRECT);

            assertEquals("t-real", token.accessToken());
            assertEquals(0, token.expiresInSeconds());
            assertTrue(authHeader.get().startsWith("Basic "));
            assertTrue(body.get().contains("grant_type=authorization_code"));
            assertTrue(body.get().contains("code=code-1"));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void jdkClientMapsNon2xxToRejected() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/token", exchange -> {
            byte[] resp = "{\"error\":\"invalid_client\"}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(401, resp.length);
            exchange.getResponseBody().write(resp);
            exchange.close();
        });
        server.start();
        try {
            String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/token";
            NotionAccountProvider.JdkHttpTokenClient client =
                    new NotionAccountProvider.JdkHttpTokenClient(url, "cid", "secret");

            ConnectorAccountException ex =
                    assertThrows(ConnectorAccountException.class, () -> client.exchange("c", REDIRECT));
            assertEquals("NOTION_TOKEN_REJECTED", ex.errorCode());
            assertFalse(ex.retryable());
        } finally {
            server.stop(0);
        }
    }
}
