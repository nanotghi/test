package com.jumpmap.donation;

import com.jumpmap.donation.chzzk.MiniJson;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 체력/배고픔 "칸" 삭제 (기본: 일정 시간 뒤 자동 복구).
 *  - 체력 칸: 최대 체력을 2씩 줄입니다 (하트 1칸 = 2).
 *  - 배고픔 칸: 마인크래프트는 배고픔 칸 수를 바꿀 수 없어서, 배고픔 수치의 "상한"을 2씩 낮춥니다
 *    (화면에는 오른쪽 칸이 계속 비어 있는 모양이 됩니다).
 * 칸마다 각자 만료 시간이 있어서, 먼저 삭제된 칸부터 하나씩 돌아옵니다.
 * settings.permanent-loss.duration-seconds 가 0 이면 예전처럼 영구 삭제입니다.
 * 기록은 plugins/JumpMapDonation/permanent-loss.json 에 저장됩니다 (죽거나 재접속·재시작해도 시간은 계속 흐릅니다).
 */
@SuppressWarnings("deprecation")
public final class PermanentLossManager {

    private static final double BASE_MAX_HEALTH = 20.0;
    private static final int BASE_FOOD = 20;
    /** 만료 시각 값: 0 이면 영구 */
    private static final long PERMANENT = 0L;

    private final JavaPlugin plugin;
    private final Path file;
    /** 플레이어 -> {체력 칸별 만료시각(ms) 목록, 배고픔 칸별 만료시각(ms) 목록} */
    private final Map<UUID, List<List<Long>>> losses = new HashMap<>();

    public PermanentLossManager(JavaPlugin plugin) {
        this.plugin = plugin;
        this.file = plugin.getDataFolder().toPath().resolve("permanent-loss.json");
        load();
    }

    private int minHearts() {
        return Math.max(1, Math.min(10, plugin.getConfig().getInt("settings.permanent-loss.min-hearts", 1)));
    }

    private int minShanks() {
        return Math.max(1, Math.min(10, plugin.getConfig().getInt("settings.permanent-loss.min-hunger-shanks", 1)));
    }

    /** 삭제된 칸이 돌아오기까지의 시간(초). 0 이면 영구. */
    public int durationSeconds() {
        return Math.max(0, plugin.getConfig().getInt("settings.permanent-loss.duration-seconds", 60));
    }

    private long newExpiry() {
        int sec = durationSeconds();
        return sec <= 0 ? PERMANENT : System.currentTimeMillis() + sec * 1000L;
    }

    private static boolean active(long expiry, long now) {
        return expiry == PERMANENT || expiry > now;
    }

    private static int countActive(List<Long> list, long now) {
        int n = 0;
        for (long e : list) {
            if (active(e, now)) {
                n++;
            }
        }
        return n;
    }

    /** 만료된 칸을 목록에서 지웁니다. 하나라도 지웠으면 true. */
    private static boolean prune(List<List<Long>> l, long now) {
        boolean changed = false;
        for (List<Long> list : l) {
            changed |= list.removeIf(e -> !active(e, now));
        }
        return changed;
    }

    private static List<List<Long>> emptyLoss() {
        List<List<Long>> l = new ArrayList<>(2);
        l.add(new ArrayList<>());
        l.add(new ArrayList<>());
        return l;
    }

    public synchronized int heartsLost(UUID id) {
        List<List<Long>> l = losses.get(id);
        return l == null ? 0 : countActive(l.get(0), System.currentTimeMillis());
    }

    public synchronized int shanksLost(UUID id) {
        List<List<Long>> l = losses.get(id);
        return l == null ? 0 : countActive(l.get(1), System.currentTimeMillis());
    }

    public synchronized int heartsLeft(UUID id) {
        return 10 - heartsLost(id);
    }

    public synchronized int shanksLeft(UUID id) {
        return 10 - shanksLost(id);
    }

    /** 이 플레이어의 배고픔 수치 상한 (칸을 잃지 않았으면 20). */
    public synchronized int foodCap(UUID id) {
        return BASE_FOOD - 2 * shanksLost(id);
    }

    /** 체력 1칸 삭제. 최소 칸 수(min-hearts)에 닿아 더 줄일 수 없으면 false. */
    public synchronized boolean addHeartLoss(Player p) {
        List<List<Long>> l = losses.computeIfAbsent(p.getUniqueId(), k -> emptyLoss());
        prune(l, System.currentTimeMillis());
        if (10 - l.get(0).size() <= minHearts()) {
            return false;
        }
        l.get(0).add(newExpiry());
        save();
        applyValues(p, l.get(0).size(), l.get(1).size());
        return true;
    }

    /** 배고픔 1칸 삭제. 최소 칸 수(min-hunger-shanks)에 닿아 더 줄일 수 없으면 false. */
    public synchronized boolean addShankLoss(Player p) {
        List<List<Long>> l = losses.computeIfAbsent(p.getUniqueId(), k -> emptyLoss());
        prune(l, System.currentTimeMillis());
        if (10 - l.get(1).size() <= minShanks()) {
            return false;
        }
        l.get(1).add(newExpiry());
        save();
        applyValues(p, l.get(0).size(), l.get(1).size());
        return true;
    }

    /** 접속/부활 때 저장된 손실을 다시 적용합니다. 이미 만료된 칸은 먼저 정리하고, 남은 게 없으면 기록을 지웁니다. */
    public synchronized void apply(Player p) {
        List<List<Long>> l = losses.get(p.getUniqueId());
        if (l == null) {
            return;
        }
        boolean changed = prune(l, System.currentTimeMillis());
        applyValues(p, l.get(0).size(), l.get(1).size());
        if (l.get(0).isEmpty() && l.get(1).isEmpty()) {
            losses.remove(p.getUniqueId());
            changed = true;
        }
        if (changed) {
            save();
        }
    }

    /**
     * 1초마다 호출: 시간이 지난 칸을 돌려줍니다. 접속 중인 플레이어는 바로 원래대로 되돌리고 알려줍니다.
     */
    public synchronized void tick() {
        if (losses.isEmpty()) {
            return;
        }
        long now = System.currentTimeMillis();
        boolean changed = false;
        Iterator<Map.Entry<UUID, List<List<Long>>>> it = losses.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, List<List<Long>>> e = it.next();
            List<List<Long>> l = e.getValue();
            int h0 = l.get(0).size();
            int s0 = l.get(1).size();
            if (!prune(l, now)) {
                continue;
            }
            changed = true;
            Player p = Bukkit.getPlayer(e.getKey());
            if (p != null) {
                applyValues(p, l.get(0).size(), l.get(1).size());
                if (l.get(0).size() < h0) {
                    p.sendMessage("§a체력 칸이 돌아왔습니다. (체력 칸: " + (10 - l.get(0).size()) + ")");
                }
                if (l.get(1).size() < s0) {
                    p.sendMessage("§a배고픔 칸이 돌아왔습니다. (배고픔 칸: " + (10 - l.get(1).size()) + ")");
                }
                if (l.get(0).isEmpty() && l.get(1).isEmpty()) {
                    it.remove();
                }
            }
            // 접속하지 않은 사람은 빈 기록을 남겨 둡니다. 다음 접속 때 apply() 가 원래 값으로 돌리고 기록을 지웁니다.
        }
        if (changed) {
            save();
        }
    }

    /** 한 명을 원래대로. 손실이 있었으면 true. */
    public synchronized boolean restore(Player p) {
        List<List<Long>> l = losses.get(p.getUniqueId());
        if (l == null) {
            return false;
        }
        l.get(0).clear();
        l.get(1).clear();
        apply(p);
        return true;
    }

    /** 모두 원래대로. 접속 중이 아닌 사람은 다음 접속 때 복구됩니다. 복구한 인원 수를 돌려줍니다. */
    public synchronized int restoreAll(Collection<? extends Player> online) {
        int count = 0;
        for (List<List<Long>> l : losses.values()) {
            if (!l.get(0).isEmpty() || !l.get(1).isEmpty()) {
                count++;
            }
            l.get(0).clear();
            l.get(1).clear();
        }
        for (Player p : online) {
            apply(p);
        }
        save();
        return count;
    }

    private void applyValues(Player p, int hearts, int shanks) {
        double max = BASE_MAX_HEALTH - 2.0 * hearts;
        if (p.getMaxHealth() != max) {
            p.setMaxHealth(max);
        }
        if (p.getHealth() > max) {
            p.setHealth(max);
        }
        int cap = BASE_FOOD - 2 * shanks;
        if (p.getFoodLevel() > cap) {
            p.setFoodLevel(cap);
        }
        if (p.getSaturation() > cap) {
            p.setSaturation(cap);
        }
    }

    // ------------------------------------------------------------------ 저장

    /** 저장 형식: {"uuid":[[체력 칸 만료시각...],[배고픔 칸 만료시각...]]}. 예전 형식 {"uuid":[잃은체력칸수,잃은배고픔칸수]} 도 읽습니다(영구로 취급). */
    private void load() {
        if (!Files.isRegularFile(file)) {
            return;
        }
        try {
            String text = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
            Map<String, Object> root = MiniJson.asObject(MiniJson.parse(text));
            if (root == null) {
                return;
            }
            for (Map.Entry<String, Object> e : root.entrySet()) {
                if (!(e.getValue() instanceof List)) {
                    continue;
                }
                List<?> v = (List<?>) e.getValue();
                if (v.size() < 2) {
                    continue;
                }
                List<List<Long>> l = emptyLoss();
                for (int i = 0; i < 2; i++) {
                    Object item = v.get(i);
                    if (item instanceof List) {
                        for (Object o : (List<?>) item) {
                            Long ex = MiniJson.toLong(o);
                            if (ex != null && l.get(i).size() < 10) {
                                l.get(i).add(ex);
                            }
                        }
                    } else {
                        Long n = MiniJson.toLong(item);
                        if (n != null) {
                            for (long k = 0; k < Math.min(10, n); k++) {
                                l.get(i).add(PERMANENT);
                            }
                        }
                    }
                }
                try {
                    losses.put(UUID.fromString(e.getKey()), l);
                } catch (IllegalArgumentException ignored) {
                    // 잘못된 UUID 는 무시
                }
            }
        } catch (IOException | RuntimeException e) {
            plugin.getLogger().warning("permanent-loss.json 을 읽지 못했습니다: " + e.getMessage());
        }
    }

    private void save() {
        StringBuilder sb = new StringBuilder("{");
        boolean first = true;
        for (Map.Entry<UUID, List<List<Long>>> e : losses.entrySet()) {
            if (!first) {
                sb.append(',');
            }
            first = false;
            sb.append(MiniJson.quote(e.getKey().toString())).append(":[");
            for (int i = 0; i < 2; i++) {
                if (i > 0) {
                    sb.append(',');
                }
                sb.append('[');
                List<Long> list = e.getValue().get(i);
                for (int j = 0; j < list.size(); j++) {
                    if (j > 0) {
                        sb.append(',');
                    }
                    sb.append(list.get(j));
                }
                sb.append(']');
            }
            sb.append(']');
        }
        sb.append('}');
        try {
            Files.createDirectories(file.toAbsolutePath().getParent());
            Files.write(file, sb.toString().getBytes(StandardCharsets.UTF_8));
        } catch (IOException ex) {
            plugin.getLogger().warning("permanent-loss.json 을 저장하지 못했습니다: " + ex.getMessage());
        }
    }
}
