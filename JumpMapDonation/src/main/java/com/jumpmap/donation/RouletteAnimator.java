package com.jumpmap.donation;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashSet;
import java.util.Set;
import java.util.List;
import java.util.Random;
import java.util.UUID;

/**
 * 디버프 룰렛 연출. 화면 가운데(타이틀)에서 후보 이름이 빠르게 바뀌다가 점점 느려지며 결과에서 멈춥니다.
 * 결과가 나오는 순간 onResult(효과 적용)를 실행합니다. 룰렛이 이미 돌고 있으면 줄을 서서 차례로 돌립니다.
 * 반드시 서버 메인 스레드에서 호출하세요.
 */
public final class RouletteAnimator {

    /** 결과를 보여주고 남겨 두는 시간(틱). 다음 룰렛은 이 시간이 지난 뒤에 시작합니다. */
    public static final int HOLD_TICKS = 40;

    private final JavaPlugin plugin;
    private final Random random = new Random();
    private final Deque<Runnable> queue = new ArrayDeque<>();
    private boolean running;
    private final HudRoulette hud;

    public RouletteAnimator(JavaPlugin plugin, HudRoulette hud) {
        this.plugin = plugin;
        this.hud = hud;
    }

    public boolean isEnabled() {
        return plugin.getConfig().getBoolean("roulette.enabled", true);
    }

    /** 줄을 서서 기다리는 룰렛 수 (돌고 있는 것 제외). */
    public int queued() {
        return queue.size();
    }

    public void play(Collection<? extends Player> targets, List<String> names, String result, Runnable onResult) {
        final List<UUID> ids = new ArrayList<>();
        for (Player p : targets) {
            ids.add(p.getUniqueId());
        }
        queue.add(() -> start(ids, names, result, onResult));
        if (!running) {
            startNext();
        }
    }

    private void startNext() {
        Runnable job = queue.poll();
        if (job == null) {
            running = false;
            return;
        }
        running = true;
        job.run();
    }

    private void start(List<UUID> ids, List<String> names, String result, Runnable onResult) {
        double seconds = Math.max(1.0, Math.min(15.0, plugin.getConfig().getDouble("roulette.duration-seconds", 3.5)));
        List<Integer> gaps = schedule((int) Math.round(seconds * 20));
        List<String> frames = buildFrames(names, result, gaps.size() + 1, random);
        // 리소스팩이 적용된 플레이어는 HUD 박스 룰렛, 나머지는 타이틀 룰렛
        Set<UUID> hudIds = new HashSet<>();
        int resultIndex = -1;
        for (DebuffType t : DebuffType.values()) {
            if (t.getDisplayName().equals(result)) {
                resultIndex = t.ordinal();
            }
        }
        if (hud != null && resultIndex >= 0) {
            for (UUID id : ids) {
                Player p = Bukkit.getPlayer(id);
                if (p != null && hud.isReady(p)) {
                    hudIds.add(id);
                }
            }
            if (!hudIds.isEmpty()) {
                int total = 0;
                for (int g : gaps) {
                    total += g;
                }
                hud.spin(new ArrayList<>(hudIds), resultIndex, total,
                        plugin.getConfig().getBoolean("roulette.sound", true));
            }
        }
        if (hud != null) {
            StringBuilder sb = new StringBuilder("룰렛 시작(결과: " + result + ") - HUD 박스: " + hudIds.size() + "명");
            for (UUID id : ids) {
                Player p = Bukkit.getPlayer(id);
                if (p != null && !hudIds.contains(id)) {
                    sb.append(" / 타이틀: ").append(hud.describe(p));
                }
            }
            if (resultIndex < 0) {
                sb.append(" / 결과 이름이 디버프 목록에 없어 타이틀로 대체");
            }
            plugin.getLogger().info(sb.toString());
        }
        showFrame(ids, hudIds, frames, 0, gaps, onResult);
    }

    private void showFrame(List<UUID> ids, Set<UUID> hudIds, List<String> frames, int index, List<Integer> gaps, Runnable onResult) {
        boolean last = index == frames.size() - 1;
        boolean sound = plugin.getConfig().getBoolean("roulette.sound", true);

        if (!last) {
            int gap = gaps.get(index);
            String title = ChatColor.GRAY + "▶ " + ChatColor.WHITE + frames.get(index) + ChatColor.GRAY + " ◀";
            for (UUID id : ids) {
                Player p = Bukkit.getPlayer(id);
                if (p == null || hudIds.contains(id)) {
                    continue;
                }
                p.sendTitle(title, ChatColor.YELLOW + "디버프 룰렛!", 0, gap + 2, 0);
                if (sound) {
                    p.playSound(p.getLocation(), "minecraft:block.note_block.hat", 0.6f, 1.4f);
                }
            }
            Bukkit.getScheduler().runTaskLater(plugin, () -> showFrame(ids, hudIds, frames, index + 1, gaps, onResult), gap);
            return;
        }

        String title = ChatColor.GOLD + "" + ChatColor.BOLD + "★ " + frames.get(index) + " ★";
        for (UUID id : ids) {
            Player p = Bukkit.getPlayer(id);
            if (p == null || hudIds.contains(id)) {
                continue;
            }
            p.sendTitle(title, ChatColor.RED + "적용!", 0, HOLD_TICKS, 10);
            if (sound) {
                p.playSound(p.getLocation(), "minecraft:entity.player.levelup", 0.8f, 1.0f);
            }
        }
        try {
            onResult.run();
        } finally {
            Bukkit.getScheduler().runTaskLater(plugin, this::finish, HOLD_TICKS);
        }
    }

    private void finish() {
        running = false;
        startNext();
    }

    // ------------------------------------------------------------------ 순수 계산 (테스트용으로 공개)

    /**
     * 프레임 사이 간격(틱)들. 처음엔 빠르고(2틱) 점점 1.2배씩 느려집니다. 합은 totalTicks 이하입니다.
     * 프레임 수는 간격 수 + 1 (첫 프레임은 바로, 마지막 프레임이 결과).
     */
    public static List<Integer> schedule(int totalTicks) {
        List<Integer> gaps = new ArrayList<>();
        double gap = 2.0;
        int sum = 0;
        while (true) {
            int g = (int) Math.round(gap);
            if (sum + g > totalTicks) {
                break;
            }
            gaps.add(g);
            sum += g;
            gap *= 1.2;
        }
        return gaps;
    }

    /** count 개의 프레임. 마지막은 항상 result, 바로 앞 프레임은 가능하면 result 가 아닌 것(아쉽게 지나가는 느낌). */
    public static List<String> buildFrames(List<String> names, String result, int count, Random rnd) {
        List<String> frames = new ArrayList<>();
        String prev = null;
        for (int i = 0; i < count - 1; i++) {
            boolean beforeLast = i == count - 2;
            String pick = pickFrom(names, prev, beforeLast ? result : null, rnd);
            frames.add(pick);
            prev = pick;
        }
        frames.add(result);
        return frames;
    }

    private static String pickFrom(List<String> names, String notPrev, String notThis, Random rnd) {
        List<String> candidates = new ArrayList<>();
        for (String n : names) {
            if (!n.equals(notPrev) && !n.equals(notThis)) {
                candidates.add(n);
            }
        }
        if (candidates.isEmpty()) { // 후보가 너무 적으면 조건을 하나씩 풀어 줍니다
            for (String n : names) {
                if (!n.equals(notThis)) {
                    candidates.add(n);
                }
            }
        }
        if (candidates.isEmpty()) {
            candidates.addAll(names);
        }
        return candidates.get(rnd.nextInt(candidates.size()));
    }
}
