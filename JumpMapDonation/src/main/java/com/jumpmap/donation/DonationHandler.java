package com.jumpmap.donation;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * 후원 금액 하나를 받아 항목을 찾고, 효과를 "한 번만" 정한 뒤 대상 전원에게 똑같이 적용합니다.
 * /jumpmapdonate(SSAPI 연동)와 치지직 직접 연동이 같이 사용합니다. 반드시 서버 메인 스레드에서 호출하세요.
 */
public final class DonationHandler {

    public enum Status { APPLIED, NO_MATCH, NOT_APPLIED, NO_TARGET }

    public static final class Outcome {
        public final Status status;
        public final DonationItem item;
        public final String applied;
        public final int targetCount;

        Outcome(Status status, DonationItem item, String applied, int targetCount) {
            this.status = status;
            this.item = item;
            this.applied = applied;
            this.targetCount = targetCount;
        }
    }

    private final JavaPlugin plugin;
    private final PriceManager priceManager;
    private final EffectManager effectManager;
    private final RouletteAnimator roulette;

    public DonationHandler(JavaPlugin plugin, PriceManager priceManager, EffectManager effectManager, RouletteAnimator roulette) {
        this.plugin = plugin;
        this.priceManager = priceManager;
        this.effectManager = effectManager;
        this.roulette = roulette;
    }

    /** scope.mode 가 ALL 인지 (후원 1건이 서버 전체에 적용되는지). */
    public boolean isScopeAll() {
        return !"TARGET".equals(plugin.getConfig().getString("scope.mode", "ALL").trim().toUpperCase(Locale.ROOT));
    }

    /** /jumpmapdonate 용: ALL 이면 playerName 과 상관없이 전체, TARGET 이면 그 플레이어 한 명. */
    public Outcome handleCommand(String playerName, int amount, String donatorName) {
        List<Player> targets;
        if (isScopeAll()) {
            targets = filter(new ArrayList<>(Bukkit.getOnlinePlayers()));
        } else {
            targets = new ArrayList<>();
            Player p = Bukkit.getPlayerExact(playerName);
            if (p != null) {
                targets.add(p);
            }
            targets = filter(targets);
        }
        return apply(targets, amount, donatorName, playerName);
    }

    /** 치지직 직접 연동용: ALL 이면 전체, TARGET 이면 scope.target-players (비어 있으면 접속 중인 모두). */
    public Outcome handleStreamer(int amount, String donatorName, String streamerName) {
        List<Player> targets = new ArrayList<>();
        if (isScopeAll()) {
            targets.addAll(Bukkit.getOnlinePlayers());
        } else {
            List<String> names = plugin.getConfig().getStringList("scope.target-players");
            if (names.isEmpty()) {
                targets.addAll(Bukkit.getOnlinePlayers());
            } else {
                for (String name : names) {
                    Player p = Bukkit.getPlayerExact(name);
                    if (p != null) {
                        targets.add(p);
                    }
                }
            }
        }
        return apply(filter(targets), amount, donatorName, streamerName);
    }

    /** 치지직 계정 이름 -> 마인크래프트 닉네임 (settings.knockback.streamer-map, 없으면 같은 이름) 으로 한 명을 찾습니다. */
    private List<Player> personalTarget(String streamerName) {
        String mc = streamerName;
        org.bukkit.configuration.ConfigurationSection map =
                plugin.getConfig().getConfigurationSection("settings.knockback.streamer-map");
        if (map != null) {
            for (String key : map.getKeys(false)) {
                if (key.equalsIgnoreCase(streamerName)) {
                    String v = map.getString(key);
                    if (v != null && !v.isEmpty()) {
                        mc = v;
                    }
                    break;
                }
            }
        }
        List<Player> one = new ArrayList<>();
        Player p = Bukkit.getPlayerExact(mc);
        if (p != null) {
            one.add(p);
        }
        return filter(one);
    }

    /** 제외 목록에 있는 닉네임과(설정 시) 관전 모드 플레이어를 뺍니다. */
    private List<Player> filter(List<Player> players) {
        Set<String> excluded = new HashSet<>();
        for (String name : plugin.getConfig().getStringList("scope.exclude-players")) {
            excluded.add(name.toLowerCase(Locale.ROOT));
        }
        boolean skipSpectators = plugin.getConfig().getBoolean("scope.skip-spectators", true);

        List<Player> result = new ArrayList<>();
        for (Player p : players) {
            if (excluded.contains(p.getName().toLowerCase(Locale.ROOT))) {
                continue;
            }
            if (skipSpectators && p.getGameMode() == GameMode.SPECTATOR) {
                continue;
            }
            result.add(p);
        }
        return result;
    }

    private Outcome apply(List<Player> targets, int amount, String donatorName, String streamerName) {
        Optional<DonationItem> resolved = priceManager.resolve(amount);
        if (!resolved.isPresent()) {
            return new Outcome(Status.NO_MATCH, null, null, 0);
        }
        DonationItem item = resolved.get();

        // 밀치기만 '후원받은 스트리머 본인'에게 적용 (settings.knockback.personal: true)
        if (item == DonationItem.KNOCKBACK
                && plugin.getConfig().getBoolean("settings.knockback.personal", false)
                && streamerName != null && !streamerName.isEmpty()) {
            targets = personalTarget(streamerName);
        }

        if (targets.isEmpty()) {
            return new Outcome(Status.NO_TARGET, item, null, 0);
        }

        // 디버프 랜덤은 여기서 한 번만 뽑아서, 모두에게 같은 효과가 가도록 합니다.
        EffectManager.Plan plan = effectManager.plan(item);
        if (plan == null) {
            return new Outcome(Status.NOT_APPLIED, item, null, 0);
        }
        final List<UUID> ids = new ArrayList<>();
        for (Player p : targets) {
            ids.add(p.getUniqueId());
        }

        // 효과를 실제로 거는 부분. 룰렛이 있으면 결과가 나오는 순간에 실행됩니다.
        Runnable applyNow = () -> {
            List<Player> applied = new ArrayList<>();
            for (UUID id : ids) {
                Player p = Bukkit.getPlayer(id);
                if (p != null) {
                    plan.applyTo(p);
                    applied.add(p);
                }
            }
            announce(plan, applied, amount, donatorName, streamerName);
        };

        // 룰렛은 '디버프' 후원에만 돕니다 (plan 에 룰렛 후보가 있을 때). 나머지 항목은 바로 적용.
        if (roulette != null && roulette.isEnabled() && plan.getRouletteNames() != null && plan.getRouletteNames().size() > 1) {
            roulette.play(targets, plan.getRouletteNames(), plan.getResultLabel(), applyNow);
        } else {
            applyNow.run();
        }
        return new Outcome(Status.APPLIED, item, plan.getName(), targets.size());
    }

    private void announce(EffectManager.Plan plan, List<Player> targets, int amount, String donatorName, String streamerName) {
        if (targets.isEmpty()) {
            return;
        }
        if (plugin.getConfig().getBoolean("broadcast-message", true)) {
            String who = targets.size() == 1 ? targets.get(0).getName() + "님" : "서버 전체(" + targets.size() + "명)";
            String from = (streamerName == null || streamerName.isEmpty())
                    ? donatorName + "님의 후원으로 "
                    : donatorName + "님이 " + streamerName + "님에게 " + amount + "원을 후원! → ";
            Bukkit.broadcastMessage(ChatColor.AQUA + "[후원] " + ChatColor.WHITE + from + who + "에게 '"
                    + ChatColor.GOLD + plan.getName() + ChatColor.WHITE + "' 효과 적용"
                    + ((streamerName == null || streamerName.isEmpty()) ? " (" + ChatColor.YELLOW + amount + "원" + ChatColor.WHITE + ")" : ""));
        }
    }
}
