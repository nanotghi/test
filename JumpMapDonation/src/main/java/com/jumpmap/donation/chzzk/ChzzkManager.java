package com.jumpmap.donation.chzzk;

import com.jumpmap.donation.DonationHandler;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;

/** 치지직 직접 연동을 서버 플러그인에 붙이는 부분: 설정 읽기, 로그인, 후원 -> 효과 전달. */
public final class ChzzkManager {

    private static final long LOGIN_TIMEOUT_MINUTES = 5L;

    private final JavaPlugin plugin;
    private final DonationHandler handler;
    private final SecureRandom random = new SecureRandom();

    private ChzzkApi api;
    private TokenManager tokens;
    private ChzzkDonationService service;
    private OAuthCallbackServer pendingLogin;

    public ChzzkManager(JavaPlugin plugin, DonationHandler handler) {
        this.plugin = plugin;
        this.handler = handler;
    }

    /** config.yml 을 읽어 준비합니다. 이미 준비돼 있으면 정리하고 다시 만듭니다. */
    public synchronized void init() {
        shutdown();
        FileConfiguration cfg = plugin.getConfig();
        if (!cfg.getBoolean("chzzk.enabled", false)) {
            plugin.getLogger().info("치지직 직접 연동은 꺼져 있습니다 (chzzk.enabled: false).");
            return;
        }
        String clientId = cfg.getString("chzzk.client-id", "").trim();
        String clientSecret = cfg.getString("chzzk.client-secret", "").trim();
        if (clientId.isEmpty() || clientSecret.isEmpty()) {
            plugin.getLogger().warning("치지직 직접 연동: chzzk.client-id / chzzk.client-secret 을 config.yml 에 입력하세요.");
            return;
        }

        api = new ChzzkApi(cfg.getString("chzzk.api-base", "https://openapi.chzzk.naver.com"),
                clientId, clientSecret, System::currentTimeMillis);
        TokenStore store = new TokenStore(plugin.getDataFolder().toPath().resolve("chzzk-token.json"));
        tokens = new TokenManager(api, store, plugin.getLogger(), System::currentTimeMillis);
        service = new ChzzkDonationService(api, tokens, SocketIoSessionSocket::new, this::onDonation,
                plugin.getLogger(), 3000L, 60000L);

        if (tokens.hasTokens() && cfg.getBoolean("chzzk.auto-start", true)) {
            service.start();
        } else if (!tokens.hasTokens()) {
            plugin.getLogger().info("치지직 연동: 아직 로그인하지 않았습니다. 게임/콘솔에서 /jmchzzk login 을 실행하세요.");
        }
    }

    public synchronized void shutdown() {
        if (pendingLogin != null) {
            pendingLogin.close();
            pendingLogin = null;
        }
        if (service != null) {
            service.shutdown();
            service = null;
        }
        api = null;
        tokens = null;
    }

    private boolean ready() {
        return service != null && tokens != null && api != null;
    }

    private static final String NOT_READY = "치지직 연동이 준비되지 않았습니다. config.yml 의 chzzk.enabled / client-id / client-secret 을 채운 뒤 /jmchzzk reload 하세요.";

    // ------------------------------------------------------------------ 명령어에서 쓰는 기능

    /** 로그인 절차를 시작하고, 브라우저에서 열 주소를 돌려줍니다. */
    public synchronized String beginLogin(CommandSender sender) throws ChzzkException {
        if (!ready()) {
            throw new ChzzkException(0, NOT_READY, null);
        }
        FileConfiguration cfg = plugin.getConfig();
        String clientId = cfg.getString("chzzk.client-id", "").trim();
        String redirect = cfg.getString("chzzk.redirect-uri", "http://localhost:8080/callback").trim();

        URI uri;
        try {
            uri = URI.create(redirect);
        } catch (IllegalArgumentException e) {
            throw new ChzzkException(0, "chzzk.redirect-uri 형식이 올바르지 않습니다: " + redirect, e);
        }
        String host = uri.getHost();
        if (host == null || !(host.equals("localhost") || host.equals("127.0.0.1"))) {
            throw new ChzzkException(0, "chzzk.redirect-uri 는 localhost 또는 127.0.0.1 주소여야 합니다 (서버를 이 PC에서 실행할 때).", null);
        }
        int port = uri.getPort() > 0 ? uri.getPort() : 80;
        String path = uri.getPath() == null || uri.getPath().isEmpty() ? "/" : uri.getPath();

        if (pendingLogin != null) {
            pendingLogin.close();
            pendingLogin = null;
        }

        String state = newState();
        OAuthCallbackServer server = new OAuthCallbackServer(port, path, state);
        CompletableFuture<String> future;
        try {
            future = server.start();
        } catch (IOException e) {
            throw new ChzzkException(0, "로그인 대기 서버를 열 수 없습니다 (포트 " + port + " 사용 중일 수 있습니다): " + e.getMessage(), e);
        }
        pendingLogin = server;

        final ChzzkApi loginApi = api;
        final TokenManager loginTokens = tokens;
        future.orTimeout(LOGIN_TIMEOUT_MINUTES, TimeUnit.MINUTES).whenCompleteAsync((code, err) -> {
            server.close();
            synchronized (ChzzkManager.this) {
                if (pendingLogin == server) {
                    pendingLogin = null;
                }
            }
            if (err != null) {
                Throwable cause = (err instanceof CompletionException && err.getCause() != null) ? err.getCause() : err;
                String why = cause instanceof java.util.concurrent.TimeoutException
                        ? "시간이 초과되었습니다 (" + LOGIN_TIMEOUT_MINUTES + "분)."
                        : String.valueOf(cause.getMessage());
                tell(sender, ChatColor.RED + "치지직 로그인 실패: " + why);
                return;
            }
            try {
                Tokens t = loginApi.exchangeCode(code, state);
                loginTokens.setTokens(t);
                synchronized (ChzzkManager.this) {
                    if (service != null && tokens == loginTokens) {
                        service.start();
                    }
                }
                tell(sender, ChatColor.GREEN + "치지직 로그인 완료! 후원 수신을 시작합니다. (/jmchzzk status 로 확인)");
            } catch (ChzzkException e) {
                tell(sender, ChatColor.RED + "치지직 로그인 실패: " + e.getMessage());
            }
        });

        return cfg.getString("chzzk.authorize-url", "https://chzzk.naver.com/account-interlock")
                + "?clientId=" + enc(clientId)
                + "&redirectUri=" + enc(redirect)
                + "&state=" + enc(state);
    }

    public synchronized String startService() {
        if (!ready()) {
            return NOT_READY;
        }
        if (!tokens.hasTokens()) {
            return "로그인이 필요합니다. /jmchzzk login 을 먼저 실행하세요.";
        }
        service.start();
        return "치지직 후원 수신을 시작합니다.";
    }

    public synchronized String stopService() {
        if (!ready()) {
            return NOT_READY;
        }
        service.stop();
        return "치지직 후원 수신을 멈췄습니다.";
    }

    public synchronized String logout() {
        if (!ready()) {
            return NOT_READY;
        }
        service.stop();
        tokens.clear();
        return "저장된 치지직 로그인 정보를 삭제했습니다.";
    }

    public synchronized List<String> status() {
        List<String> lines = new ArrayList<>();
        FileConfiguration cfg = plugin.getConfig();
        if (!ready()) {
            lines.add(NOT_READY);
            return lines;
        }
        lines.add("상태: " + describeState(service.getState()));
        lines.add("로그인 정보: " + (tokens.hasTokens() ? "있음" : "없음 (/jmchzzk login)"));
        String err = service.getLastError();
        if (err != null && !err.isEmpty()) {
            lines.add("마지막 문제: " + err);
        }
        long last = service.getLastDonationAtMillis();
        lines.add("마지막 후원 수신: " + (last == 0L ? "없음" : new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date(last))));
        lines.add("효과 대상: " + (handler.isScopeAll() ? "서버에 접속 중인 모든 플레이어 (scope.mode: ALL)"
                : "scope.target-players (scope.mode: TARGET)"));
        return lines;
    }

    /** 치지직 없이, 후원이 온 것처럼 효과를 시험합니다. 서버 메인 스레드에서 호출하세요. */
    public String simulate(int amount, String nickname) {
        DonationHandler.Outcome o = deliver(new DonationEvent(nickname, amount, "", "CHAT", ""));
        if (o == null) {
            return "금액이 올바르지 않습니다.";
        }
        switch (o.status) {
            case APPLIED:
                return "'" + o.applied + "' 효과를 " + o.targetCount + "명에게 적용했습니다.";
            case NO_MATCH:
                return amount + "원에 해당하는 항목이 없습니다. (/jmprice list)";
            case NO_TARGET:
                return "효과를 받을 플레이어가 없습니다. (scope 설정과 접속 상태 확인)";
            default:
                return "효과를 적용하지 못했습니다. (콘솔 로그 확인)";
        }
    }

    // ------------------------------------------------------------------ 후원 -> 효과

    /** 소켓 스레드에서 호출됩니다. 효과 적용은 메인 스레드에서 합니다. */
    private void onDonation(DonationEvent event) {
        if (!plugin.isEnabled()) {
            return;
        }
        Bukkit.getScheduler().runTask(plugin, () -> deliver(event));
    }

    private DonationHandler.Outcome deliver(DonationEvent event) {
        if (event.getPayAmount() <= 0) {
            return null;
        }
        int amount = (int) Math.min(Integer.MAX_VALUE, event.getPayAmount());
        DonationHandler.Outcome outcome = handler.handleStreamer(amount, event.getDonatorNickname());
        if (outcome.status == DonationHandler.Status.NO_TARGET) {
            plugin.getLogger().info("후원(" + amount + "원)이 도착했지만 효과를 받을 플레이어가 없어 무시했습니다.");
        } else if (outcome.status == DonationHandler.Status.NO_MATCH) {
            plugin.getLogger().info("후원(" + amount + "원)에 해당하는 항목이 없습니다. (/jmprice list 로 가격 확인)");
        }
        return outcome;
    }

    // ------------------------------------------------------------------ 도우미

    private void tell(CommandSender sender, String message) {
        plugin.getLogger().info(ChatColor.stripColor(message));
        if (!plugin.isEnabled()) {
            return;
        }
        Bukkit.getScheduler().runTask(plugin, () -> sender.sendMessage(message));
    }

    private static String describeState(ChzzkDonationService.State s) {
        switch (s) {
            case SUBSCRIBED:
                return "후원 수신 중";
            case CONNECTING:
                return "연결 중";
            case RECONNECTING:
                return "연결이 끊겨 다시 시도 중";
            case NEEDS_LOGIN:
                return "다시 로그인 필요";
            default:
                return "멈춤";
        }
    }

    private String newState() {
        byte[] bytes = new byte[18];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String enc(String v) {
        return URLEncoder.encode(v, StandardCharsets.UTF_8);
    }
}
