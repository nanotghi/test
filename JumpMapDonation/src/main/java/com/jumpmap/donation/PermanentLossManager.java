package com.jumpmap.donation;

import com.jumpmap.donation.chzzk.MiniJson;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 체력/배고픔 "칸" 영구 삭제.
 *  - 체력 칸: 최대 체력을 2씩 줄입니다 (하트 1칸 = 2). 죽었다 살아나도, 재접속/서버 재시작 후에도 유지됩니다.
 *  - 배고픔 칸: 마인크래프트는 배고픔 칸 수를 바꿀 수 없어서, 배고픔 수치의 "상한"을 2씩 낮춥니다
 *    (화면에는 오른쪽 칸이 계속 비어 있는 모양이 됩니다).
 * 기록은 plugins/JumpMapDonation/permanent-loss.json 에 저장됩니다.
 */
@SuppressWarnings("deprecation")
public final class PermanentLossManager {

    private static final double BASE_MAX_HEALTH = 20.0;
    private static final int BASE_FOOD = 20;

    private final JavaPlugin plugin;
    private final Path file;
    /** 플레이어 -> {없앤 체력 칸 수, 없앤 배고픔 칸 수} */
    private final Map<UUID, int[]> losses = new HashMap<>();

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

    public synchronized int heartsLost(UUID id) {
        int[] l = losses.get(id);
        return l == null ? 0 : l[0];
    }

    public synchronized int shanksLost(UUID id) {
        int[] l = losses.get(id);
        return l == null ? 0 : l[1];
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

    /** 체력 1칸 영구 삭제. 최소 칸 수(min-hearts)에 닿아 더 줄일 수 없으면 false. */
    public synchronized boolean addHeartLoss(Player p) {
        int[] l = losses.computeIfAbsent(p.getUniqueId(), k -> new int[2]);
        if (10 - l[0] <= minHearts()) {
            return false;
        }
        l[0]++;
        save();
        applyValues(p, l[0], l[1]);
        return true;
    }

    /** 배고픔 1칸 영구 삭제. 최소 칸 수(min-hunger-shanks)에 닿아 더 줄일 수 없으면 false. */
    public synchronized boolean addShankLoss(Player p) {
        int[] l = losses.computeIfAbsent(p.getUniqueId(), k -> new int[2]);
        if (10 - l[1] <= minShanks()) {
            return false;
        }
        l[1]++;
        save();
        applyValues(p, l[0], l[1]);
        return true;
    }

    /** 접속/부활 때 저장된 손실을 다시 적용합니다. 복구가 예약된(0,0) 기록이면 원래대로 돌리고 기록을 지웁니다. */
    public synchronized void apply(Player p) {
        int[] l = losses.get(p.getUniqueId());
        if (l == null) {
            return;
        }
        applyValues(p, l[0], l[1]);
        if (l[0] == 0 && l[1] == 0) {
            losses.remove(p.getUniqueId());
            save();
        }
    }

    /** 한 명을 원래대로. 손실이 있었으면 true. */
    public synchronized boolean restore(Player p) {
        int[] l = losses.get(p.getUniqueId());
        if (l == null) {
            return false;
        }
        l[0] = 0;
        l[1] = 0;
        apply(p);
        return true;
    }

    /** 모두 원래대로. 접속 중이 아닌 사람은 다음 접속 때 복구됩니다. 복구한 인원 수를 돌려줍니다. */
    public synchronized int restoreAll(Collection<? extends Player> online) {
        int count = 0;
        for (int[] l : losses.values()) {
            if (l[0] != 0 || l[1] != 0) {
                count++;
            }
            l[0] = 0;
            l[1] = 0;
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
                Long h = MiniJson.toLong(v.get(0));
                Long s = MiniJson.toLong(v.get(1));
                if (h == null || s == null) {
                    continue;
                }
                try {
                    losses.put(UUID.fromString(e.getKey()), new int[] {(int) Math.max(0, Math.min(10, h)), (int) Math.max(0, Math.min(10, s))});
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
        for (Map.Entry<UUID, int[]> e : losses.entrySet()) {
            if (!first) {
                sb.append(',');
            }
            first = false;
            sb.append(MiniJson.quote(e.getKey().toString())).append(":[").append(e.getValue()[0]).append(',').append(e.getValue()[1]).append(']');
        }
        sb.append('}');
        try {
            Files.createDirectories(file.toAbsolutePath().getParent());
            Files.write(file, sb.toString().getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            plugin.getLogger().warning("permanent-loss.json 을 저장하지 못했습니다: " + e.getMessage());
        }
    }
}
