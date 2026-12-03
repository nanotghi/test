package com.jumpmap.donation.chzzk;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 로그인 때만 잠깐 여는 로컬 웹서버(127.0.0.1). 치지직이 리디렉션해 주는 인증 코드를 받습니다.
 * state 가 맞지 않는 요청은 무시합니다.
 */
public final class OAuthCallbackServer implements AutoCloseable {

    private final int port;
    private final String path;
    private final String expectedState;
    private final CompletableFuture<String> future = new CompletableFuture<>();
    private HttpServer server;
    private ExecutorService executor;

    public OAuthCallbackServer(int port, String path, String expectedState) {
        this.port = port;
        this.path = (path == null || path.isEmpty()) ? "/" : path;
        this.expectedState = expectedState;
    }

    /** 서버를 열고, 인증 코드를 받으면 완료되는 future 를 돌려줍니다. */
    public CompletableFuture<String> start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), 0);
        executor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "JumpMapDonation-OAuthCallback");
            t.setDaemon(true);
            return t;
        });
        server.setExecutor(executor);
        server.createContext(path, this::handle);
        server.start();
        return future;
    }

    private void handle(HttpExchange ex) throws IOException {
        try {
            if (!"GET".equals(ex.getRequestMethod())) {
                respond(ex, 405, "허용되지 않는 요청입니다.");
                return;
            }
            Map<String, String> q = parseQuery(ex.getRequestURI().getRawQuery());
            if (!expectedState.equals(q.get("state"))) {
                respond(ex, 400, "잘못된 요청입니다. (state 불일치)");
                return;
            }
            if (q.containsKey("error")) {
                respond(ex, 400, "로그인이 취소되었거나 실패했습니다. 마인크래프트로 돌아가 다시 시도하세요.");
                future.completeExceptionally(new ChzzkException(-1, "치지직 로그인이 거절되었습니다: " + q.get("error"), null));
                return;
            }
            String code = q.get("code");
            if (code == null || code.isEmpty()) {
                respond(ex, 400, "인증 코드가 없습니다.");
                return;
            }
            respond(ex, 200, "치지직 연동이 완료되었습니다. 이 창을 닫고 마인크래프트로 돌아가세요.");
            future.complete(code);
        } finally {
            ex.close();
        }
    }

    private static void respond(HttpExchange ex, int status, String message) throws IOException {
        byte[] body = ("<!doctype html><html><head><meta charset=\"utf-8\"><title>JumpMapDonation</title></head><body><p>"
                + message + "</p></body></html>").getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "text/html; charset=utf-8");
        ex.sendResponseHeaders(status, body.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(body);
        }
    }

    static Map<String, String> parseQuery(String raw) {
        Map<String, String> map = new HashMap<>();
        if (raw == null || raw.isEmpty()) {
            return map;
        }
        for (String pair : raw.split("&")) {
            int eq = pair.indexOf('=');
            String k = eq < 0 ? pair : pair.substring(0, eq);
            String v = eq < 0 ? "" : pair.substring(eq + 1);
            try {
                map.put(URLDecoder.decode(k, StandardCharsets.UTF_8), URLDecoder.decode(v, StandardCharsets.UTF_8));
            } catch (IllegalArgumentException ignored) {
                // 잘못된 퍼센트 인코딩은 무시
            }
        }
        return map;
    }

    @Override
    public void close() {
        if (!future.isDone()) {
            future.completeExceptionally(new ChzzkException(-1, "로그인 대기가 취소되었습니다.", null));
        }
        if (server != null) {
            server.stop(0);
            server = null;
        }
        if (executor != null) {
            executor.shutdownNow();
            executor = null;
        }
    }
}
