package com.jumpmap.donation.chzzk;

import com.jumpmap.donation.DonationHandler;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.nio.file.Path;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 치지직 직접 연동(여러 스트리머)을 서버 플러그인에 붙이는 부분: 설정 읽기, 로그인 안내, 후원 -> 효과 전달. */
public final class ChzzkManager {

    private static final String NOT_READY = "치지직 연동이 준비되지 않았습니다. config.yml 의 chzzk.enabled / client-id / client-secret 을 채운 뒤 /jmchzzk reload 하세요.";

    private final JavaPlugin plugin;
    private final DonationHandler handler;
    private ChzzkHub hub;

    public ChzzkManager(JavaPlugin plugin, DonationHandler handler) {
        this.plugin = plugin;
        this.handler = handler;
    }

    private final ChzzkHub.Settings settings = new ChzzkHub.Settings() {
        @Override
        public String defaultClientId() {
            return plugin.getConfig().getString("chzzk.client-id", "");
        }

        @Override
        public String defaultClientSecret() {
            return plugin.getConfig().getString("chzzk.client-secret", "");
        }

        @Override
        public Map<String, String[]> accountCredentials() {
            Map<String, String[]> map = new HashMap<>();
            ConfigurationSection sec = plugin.getConfig().getConfigurationSection("chzzk.accounts");
            if (sec != null) {
                for (String key : sec.getKeys(false)) {
                    String id = sec.getString(key + ".client-id", "").trim();
                    String secret = sec.getString(key + ".client-secret", "").trim();
                    if (!id.isEmpty() && !secret.isEmpty()) {
                        map.put(key, new String[] {id, secret});
                    }
                }
            }
            return map;
        }

        @Override
        public String apiBase() {
            return plugin.getConfig().getString("chzzk.api-base", "https://openapi.chzzk.naver.com");
        }

        @Override
        public String authorizeUrl() {
            return plugin.getConfig().getString("chzzk.authorize-url", "https://chzzk.naver.com/account-interlock");
        }

        @Override
        public String redirectUri() {
            return plugin.getConfig().getString("chzzk.redirect-uri", "http://localhost:8080/callback");
        }

        @Override
        public boolean autoStart() {
            return plugin.getConfig().getBoolean("chzzk.auto-start", true);
        }
    };

    /** config.yml 을 읽어 준비합니다. 이미 준비돼 있으면 정리하고 다시 만듭니다. */
    public synchronized void init() {
        shutdown();
        FileConfiguration cfg = plugin.getConfig();
        if (!cfg.getBoolean("chzzk.enabled", false)) {
            plugin.getLogger().info("치지직 직접 연동은 꺼져 있습니다 (chzzk.enabled: false).");
            return;
        }
        if (settings.defaultClientId().trim().isEmpty() && settings.accountCredentials().isEmpty()) {
            plugin.getLogger().warning("치지직 직접 연동: chzzk.client-id / chzzk.client-secret 을 config.yml 에 입력하세요.");
            return;
        }
        Path dataDir = plugin.getDataFolder().toPath();
        hub = new ChzzkHub(settings, dataDir.resolve("chzzk"), dataDir.resolve("chzzk-token.json"),
                SocketIoSessionSocket::new, this::onDonation, plugin.getLogger(), System::currentTimeMillis, 3000L, 60000L);
        hub.init();
    }

    public synchronized void shutdown() {
        if (hub != null) {
            hub.shutdown();
            hub = null;
        }
    }

    private synchronized ChzzkHub requireHub() throws ChzzkException {
        if (hub == null) {
            throw new ChzzkException(0, NOT_READY, null);
        }
        return hub;
    }

    // ------------------------------------------------------------------ 명령어에서 쓰는 기능

    /** 로그인을 시작하고 Login 을 돌려줍니다. 로그인이 끝나면(어느 방식이든) sender 에게 알립니다. */
    public ChzzkHub.Login beginLogin(CommandSender sender, String name) throws ChzzkException {
        ChzzkHub.Login login = requireHub().beginLogin(name);
        login.result.whenComplete((acc, err) -> {
            if (err == null) {
                tell(sender, ChatColor.GREEN + "치지직 로그인 완료: " + acc + " (후원 수신을 시작합니다)");
            } else {
                Throwable cause = (err instanceof java.util.concurrent.CompletionException && err.getCause() != null) ? err.getCause() : err;
                String msg = cause instanceof java.util.concurrent.TimeoutException
                        ? "시간이 초과되었습니다 (15분)." : String.valueOf(cause.getMessage());
                tell(sender, ChatColor.RED + "치지직 로그인 실패(" + name + "): " + msg);
            }
        });
        return login;
    }

    /** 다른 PC에서 로그인한 뒤 복사해 온 주소로 마칩니다. 네트워크를 쓰므로 비동기로 처리합니다. */
    public void loginCode(CommandSender sender, String name, String input) throws ChzzkException {
        ChzzkHub h = requireHub();
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            try {
                h.completeLoginFromInput(name, input);
            } catch (ChzzkException e) {
                tell(sender, ChatColor.RED + "치지직 로그인 실패(" + name + "): " + e.getMessage());
            }
        });
    }

    public String start(String name) {
        try {
            List<String> started = requireHub().start(name);
            return started.isEmpty() ? "시작할 계정이 없습니다. (로그인한 계정이 없음)" : "후원 수신을 시작합니다: " + String.join(", ", started);
        } catch (ChzzkException e) {
            return e.getMessage();
        }
    }

    public String stop(String name) {
        try {
            List<String> stopped = requireHub().stop(name);
            return stopped.isEmpty() ? "멈출 계정이 없습니다." : "후원 수신을 멈췄습니다: " + String.join(", ", stopped);
        } catch (ChzzkException e) {
            return e.getMessage();
        }
    }

    public String logout(String name) {
        try {
            requireHub().logout(name);
            return "'" + name + "' 의 로그인 정보를 삭제했습니다.";
        } catch (ChzzkException e) {
            return e.getMessage();
        }
    }

    public List<String> status() {
        List<String> lines = new ArrayList<>();
        ChzzkHub h;
        try {
            h = requireHub();
        } catch (ChzzkException e) {
            lines.add(e.getMessage());
            return lines;
        }
        List<ChzzkHub.AccountInfo> infos = h.status();
        if (infos.isEmpty()) {
            lines.add("등록된 계정이 없습니다. /jmchzzk login <이름> 으로 추가하세요.");
        }
        SimpleDateFormat fmt = new SimpleDateFormat("MM-dd HH:mm:ss");
        for (ChzzkHub.AccountInfo a : infos) {
            StringBuilder sb = new StringBuilder();
            sb.append(a.name).append(" : ").append(a.loggedIn ? describeState(a.state) : "로그인 필요");
            if (a.lastDonationAtMillis != 0L) {
                sb.append(" (마지막 후원 ").append(fmt.format(new Date(a.lastDonationAtMillis))).append(")");
            }
            if (a.lastError != null && !a.lastError.isEmpty()) {
                sb.append(" - 문제: ").append(a.lastError);
            }
            lines.add(sb.toString());
        }
        lines.add("효과 대상: " + (handler.isScopeAll() ? "서버에 접속 중인 모든 플레이어 (scope.mode: ALL)"
                : "scope.target-players (scope.mode: TARGET)"));
        return lines;
    }

    /** 치지직 없이, 후원이 온 것처럼 효과를 시험합니다. 서버 메인 스레드에서 호출하세요. */
    public String simulate(int amount, String nickname) {
        DonationHandler.Outcome o = deliver("테스트", new DonationEvent(nickname, amount, "", "CHAT", ""));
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
    private void onDonation(String account, DonationEvent event) {
        if (!plugin.isEnabled()) {
            return;
        }
        Bukkit.getScheduler().runTask(plugin, () -> deliver(account, event));
    }

    private DonationHandler.Outcome deliver(String account, DonationEvent event) {
        if (event.getPayAmount() <= 0) {
            return null;
        }
        int amount = (int) Math.min(Integer.MAX_VALUE, event.getPayAmount());
        DonationHandler.Outcome outcome = handler.handleStreamer(amount, event.getDonatorNickname(), account);
        if (outcome.status == DonationHandler.Status.NO_TARGET) {
            plugin.getLogger().info("[" + account + "] 후원(" + amount + "원)이 도착했지만 효과를 받을 플레이어가 없어 무시했습니다.");
        } else if (outcome.status == DonationHandler.Status.NO_MATCH) {
            plugin.getLogger().info("[" + account + "] 후원(" + amount + "원)에 해당하는 항목이 없습니다. (/jmprice list 로 가격 확인)");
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
}
