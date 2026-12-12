package net.linlan.dsh.plugin.connectors.oauth;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;

/** 通用 OAuth2 工具：状态生成、表单编码、Basic 认证头，避免各 Provider 重复实现。 */
public final class OAuth2Support {

    private static final SecureRandom RANDOM = new SecureRandom();

    private OAuth2Support() {
    }

    /**
     * 生成 24 字节随机 state，Base64url 无填充。
     *
     * @return 一次性 state
     */
    public static String secureState() {
        byte[] bytes = new byte[24];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /**
     * 生成 OAuth2 授权请求 URL。
     *
     * @param endpoint   授权端点
     * @param clientId   客户端 ID
     * @param redirectUri 回调地址
     * @param state      一次性状态
     * @param extraQuery 额外查询参数（如 scope），可为 null
     * @return 授权 URL
     */
    public static String authorizeUrl(String endpoint, String clientId, String redirectUri,
                                      String state, String extraQuery) {
        StringBuilder builder = new StringBuilder(endpoint);
        builder.append(endpoint.contains("?") ? "&" : "?")
                .append("client_id=").append(enc(clientId))
                .append("&response_type=code")
                .append("&redirect_uri=").append(enc(redirectUri))
                .append("&state=").append(enc(state));
        if (extraQuery != null && !extraQuery.isBlank()) {
            builder.append("&").append(extraQuery);
        }
        return builder.toString();
    }

    /**
     * 构建 application/x-www-form-urlencoded 表单体。
     *
     * @param pairs 键值对
     * @return 表单字符串
     */
    public static String formBody(String... pairs) {
        if (pairs.length % 2 != 0) {
            throw new IllegalArgumentException("form pairs must be key/value pairs");
        }
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < pairs.length; i += 2) {
            if (builder.length() > 0) {
                builder.append("&");
            }
            builder.append(enc(pairs[i])).append("=").append(enc(pairs[i + 1]));
        }
        return builder.toString();
    }

    /**
     * 生成 HTTP Basic 认证头值。
     *
     * @param clientId     客户端 ID
     * @param clientSecret 客户端密钥
     * @return Basic base64 值
     */
    public static String basicAuth(String clientId, String clientSecret) {
        String raw = clientId + ":" + clientSecret;
        return "Basic " + Base64.getEncoder().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    public static String enc(String value) {
        return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
    }
}
