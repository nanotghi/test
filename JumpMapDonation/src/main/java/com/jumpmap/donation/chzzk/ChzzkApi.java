package com.jumpmap.donation.chzzk;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Collections;
import java.util.Map;
import java.util.function.LongSupplier;

/** 치지직 Open API(REST) 호출. 오류는 모두 ChzzkException 으로 던집니다. */
public final class ChzzkApi {

    private static final long DEFAULT_EXPIRES_IN_SECONDS = 86400L;

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final String base;
    private final String clientId;
    private final String clientSecret;
    private final LongSupplier clock;

    public ChzzkApi(String apiBase, String clientId, String clientSecret, LongSupplier clock) {
        String b = apiBase == null ? "" : apiBase.trim();
        while (b.endsWith("/")) {
            b = b.substring(0, b.length() - 1);
        }
        this.base = b;
        this.clientId = clientId;
        this.clientSecret = clientSecret;
        this.clock = clock;
    }

    /** OAuth 인증 코드를 토큰으로 교환합니다. */
    public Tokens exchangeCode(String code, String state) throws ChzzkException {
        String body = "{\"grantType\":\"authorization_code\""
                + ",\"clientId\":" + MiniJson.quote(clientId)
                + ",\"clientSecret\":" + MiniJson.quote(clientSecret)
                + ",\"code\":" + MiniJson.quote(code)
                + ",\"state\":" + MiniJson.quote(state) + "}";
        return parseTokens(send(HttpRequest.newBuilder(uri("/auth/v1/token")).POST(HttpRequest.BodyPublishers.ofString(body)), null));
    }

    /** 리프레시 토큰으로 새 토큰을 받습니다. 리프레시 토큰은 1회용입니다. */
    public Tokens refresh(String refreshToken) throws ChzzkException {
        String body = "{\"grantType\":\"refresh_token\""
                + ",\"clientId\":" + MiniJson.quote(clientId)
                + ",\"clientSecret\":" + MiniJson.quote(clientSecret)
                + ",\"refreshToken\":" + MiniJson.quote(refreshToken) + "}";
        return parseTokens(send(HttpRequest.newBuilder(uri("/auth/v1/token")).POST(HttpRequest.BodyPublishers.ofString(body)), null));
    }

    /** 유저 세션을 만들고 소켓 접속 URL 을 돌려줍니다. */
    public String createUserSession(String accessToken) throws ChzzkException {
        Map<String, Object> content = send(HttpRequest.newBuilder(uri("/open/v1/sessions/auth")).GET(), accessToken);
        String url = MiniJson.getString(content, "url");
        if (url == null || url.isEmpty()) {
            throw new ChzzkException(-1, "세션 주소가 응답에 없습니다.", null);
        }
        validateSessionUrl(url);
        return url;
    }

    /** 세션에 후원 이벤트 구독을 요청합니다. sessionKey 는 쿼리 파라미터로 보냅니다. */
    public void subscribeDonation(String accessToken, String sessionKey) throws ChzzkException {
        String path = "/open/v1/sessions/events/subscribe/donation?sessionKey=" + enc(sessionKey);
        send(HttpRequest.newBuilder(uri(path)).POST(HttpRequest.BodyPublishers.noBody()), accessToken);
    }

    // ------------------------------------------------------------------ 내부

    private URI uri(String pathAndQuery) {
        return URI.create(base + pathAndQuery);
    }

    private static String enc(String v) {
        return URLEncoder.encode(v, StandardCharsets.UTF_8);
    }

    private static void validateSessionUrl(String url) throws ChzzkException {
        URI u;
        try {
            u = URI.create(url);
        } catch (IllegalArgumentException e) {
            throw new ChzzkException(-1, "세션 주소 형식이 올바르지 않습니다.", e);
        }
        String host = u.getHost();
        boolean https = "https".equalsIgnoreCase(u.getScheme());
        boolean naver = host != null && (host.equals("naver.com") || host.endsWith(".naver.com"));
        if (!https || !naver) {
            throw new ChzzkException(-1, "허용되지 않은 세션 주소입니다 (host: " + host + ").", null);
        }
    }

    private Tokens parseTokens(Map<String, Object> content) throws ChzzkException {
        String access = MiniJson.getString(content, "accessToken");
        String refresh = MiniJson.getString(content, "refreshToken");
        if (access == null || refresh == null) {
            throw new ChzzkException(-1, "토큰 응답에 필요한 값이 없습니다.", null);
        }
        Long expiresIn = MiniJson.toLong(content.get("expiresIn"));
        long seconds = expiresIn == null || expiresIn <= 0 ? DEFAULT_EXPIRES_IN_SECONDS : expiresIn;
        return new Tokens(access, refresh, clock.getAsLong() + seconds * 1000L);
    }

    /** 요청을 보내고 응답의 content 객체를 돌려줍니다. 응답 본문(토큰 포함 가능)은 오류 메시지에 넣지 않습니다. */
    private Map<String, Object> send(HttpRequest.Builder builder, String accessToken) throws ChzzkException {
        builder.timeout(Duration.ofSeconds(15))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json");
        if (accessToken != null) {
            builder.header("Authorization", "Bearer " + accessToken);
        }

        HttpResponse<String> res;
        try {
            res = http.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new ChzzkException(-1, "네트워크 오류: " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ChzzkException(-1, "요청이 중단되었습니다.", e);
        }

        int status = res.statusCode();
        String text = res.body();
        Map<String, Object> root = null;
        if (text != null && !text.trim().isEmpty()) {
            try {
                root = MiniJson.asObject(MiniJson.parse(text));
            } catch (IllegalArgumentException ignored) {
                // JSON 이 아닌 본문
            }
        }

        Long apiCode = root == null ? null : MiniJson.toLong(root.get("code"));
        boolean httpOk = status >= 200 && status < 300;
        boolean ok = httpOk && (apiCode == null || apiCode == 200L);
        if (!ok) {
            String msg = MiniJson.getString(root, "message");
            int shown = (httpOk && apiCode != null) ? apiCode.intValue() : status;
            throw new ChzzkException(shown, "치지직 API 오류 (HTTP " + status
                    + (apiCode != null ? ", code " + apiCode : "") + ")" + (msg != null ? ": " + msg : ""), null);
        }

        Map<String, Object> content = MiniJson.asObject(root == null ? null : root.get("content"));
        return content == null ? Collections.<String, Object>emptyMap() : content;
    }
}
