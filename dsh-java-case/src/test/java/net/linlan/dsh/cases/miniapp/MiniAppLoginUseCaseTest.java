package net.linlan.dsh.cases.miniapp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import net.linlan.dsh.api.dto.MiniAppLoginRequestDTO;
import net.linlan.dsh.api.dto.MiniAppLoginResponseDTO;
import net.linlan.dsh.api.response.Response;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class MiniAppLoginUseCaseTest {

    private final HttpClient httpClient = HttpClient.newHttpClient();
    private HttpServer server;

    @AfterEach
    void tearDown() {
        if (this.server != null) {
            this.server.stop(0);
        }
    }

    @Test
    void returnsConfigErrorWhenAppIdOrSecretMissing() {
        MiniAppLoginUseCase useCase = useCase(null, null);

        Response<MiniAppLoginResponseDTO> response = useCase.login(new MiniAppLoginRequestDTO("code-1"));

        assertEquals("50300", response.code());
    }

    @Test
    void rejectsBlankCodeBeforeCallingWechat() {
        MiniAppLoginUseCase useCase = useCase("app-id", "secret");

        assertEquals("40000", useCase.login(null).code());
        assertEquals("40000", useCase.login(new MiniAppLoginRequestDTO(" ")).code());
    }

    @Test
    void exchangesCodeForSessionToken() throws Exception {
        server = jsonServer("{\"openid\":\"openid-1\",\"session_key\":\"key\"}");
        MiniAppLoginUseCase useCase = useCase("app-id", "secret");

        Response<MiniAppLoginResponseDTO> response = useCase.login(new MiniAppLoginRequestDTO("code-1"));

        assertEquals("00000", response.code());
        assertNotNull(response.data());
        assertTrue(response.data().token().startsWith("mini_"));
        assertNotNull(response.data().expiresAt());
        assertEquals(Boolean.TRUE, useCase.validateSession(response.data().token()).data());
    }

    @Test
    void mapsWechatErrcodeTo40101() throws Exception {
        server = jsonServer("{\"errcode\":40029,\"errmsg\":\"invalid code\"}");
        MiniAppLoginUseCase useCase = useCase("app-id", "secret");

        Response<MiniAppLoginResponseDTO> response = useCase.login(new MiniAppLoginRequestDTO("bad-code"));

        assertEquals("40101", response.code());
        assertTrue(response.info().contains("invalid code"));
    }

    @Test
    void mapsMissingOpenIdTo40102() throws Exception {
        server = jsonServer("{\"session_key\":\"key\"}");
        MiniAppLoginUseCase useCase = useCase("app-id", "secret");

        assertEquals("40102", useCase.login(new MiniAppLoginRequestDTO("code-1")).code());
    }

    @Test
    void mapsTransportFailureTo50200() {
        MiniAppLoginUseCase useCase = new MiniAppLoginUseCase(
                this.httpClient, "http://127.0.0.1:1/sns/jscode2session", "app-id", "secret");

        assertEquals("50200", useCase.login(new MiniAppLoginRequestDTO("code-1")).code());
    }

    @Test
    void rejectsBlankOrUnknownSessionToken() {
        MiniAppLoginUseCase useCase = useCase("app-id", "secret");

        assertEquals(Boolean.FALSE, useCase.validateSession(null).data());
        assertEquals(Boolean.FALSE, useCase.validateSession(" ").data());
        assertEquals(Boolean.FALSE, useCase.validateSession("mini_unknown").data());
    }

    private MiniAppLoginUseCase useCase(String appid, String secret) {
        String endpoint = this.server == null
                ? "http://127.0.0.1:1/sns/jscode2session"
                : "http://127.0.0.1:" + this.server.getAddress().getPort() + "/sns/jscode2session";
        return new MiniAppLoginUseCase(this.httpClient, endpoint, appid, secret);
    }

    private HttpServer jsonServer(String body) throws Exception {
        HttpServer httpServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        httpServer.createContext("/sns/jscode2session", exchange -> {
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream responseBody = exchange.getResponseBody()) {
                responseBody.write(bytes);
            }
        });
        httpServer.start();
        return httpServer;
    }
}
