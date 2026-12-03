package com.jumpmap.donation;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.function.Consumer;

public class EffectManager {

    private static final float DEFAULT_WALK_SPEED = 0.2f;

    private final JavaPlugin plugin;
    private final PermanentLossManager loss;
    private final Random random = new Random();

    // 구속된 플레이어의 고정 좌표
    private final Map<UUID, Location> rootedAnchors = new HashMap<>();
    // 조작키 반전 중인 플레이어의 원래 걷기 속도 / 해제 타이머
    private final Map<UUID, Float> reversedOriginalSpeed = new HashMap<>();
    private final Map<UUID, BukkitTask> reverseTasks = new HashMap<>();

    public EffectManager(JavaPlugin plugin, PermanentLossManager loss) {
        this.plugin = plugin;
        this.loss = loss;
    }

    /** 한 번 정해진 효과. 같은 효과를 여러 플레이어에게 적용할 때 씁니다. */
    public static final class Plan {
        private final String name;
        private final Consumer<Player> action;

        Plan(String name, Consumer<Player> action) {
            this.name = name;
            this.action = action;
        }

        /** 방송 메시지에 쓸 이름. 예: "디버프: 독" */
        public String getName() {
            return name;
        }

        public void applyTo(Player player) {
            action.accept(player);
        }
    }

    /**
     * 후원 항목에 해당하는 효과를 정합니다. 디버프는 여기서 한 번만 랜덤으로 뽑습니다.
     * 적용할 수 없으면 null (예: 켜져 있는 디버프가 하나도 없음).
     */
    public Plan plan(DonationItem item) {
        switch (item) {
            case INSTANT_DEATH:
                return new Plan(item.getDisplayName(), p -> p.setHealth(0.0));
            case RESET:
                return new Plan(item.getDisplayName(), this::resetToSpawn);
            case DEBUFF_REMOVE:
                return new Plan(item.getDisplayName(), this::clearDebuffs);
            case KNOCKBACK:
                return new Plan(item.getDisplayName(), this::knockback);
            case DEBUFF:
                DebuffType type = DebuffType.pickRandom(enabledDebuffs(), random);
                if (type == null) {
                    plugin.getLogger().warning("settings.debuffs 에서 켜져 있는 디버프가 없습니다.");
                    return null;
                }
                return new Plan("디버프: " + type.getDisplayName(), p -> applyDebuff(type, p));
            default:
                plugin.getLogger().warning("처리되지 않은 DonationItem: " + item);
                return null;
        }
    }

    /** 한 명에게 바로 적용하고 적용된 효과 이름을 돌려줍니다. 적용할 수 없으면 null. */
    public String apply(DonationItem item, Player player) {
        Plan plan = plan(item);
        if (plan == null) {
            return null;
        }
        plan.applyTo(player);
        return plan.getName();
    }

    private List<DebuffType> enabledDebuffs() {
        List<DebuffType> list = new ArrayList<>();
        for (DebuffType type : DebuffType.values()) {
            if (plugin.getConfig().getBoolean(type.getTogglePath(), true)) {
                list.add(type);
            }
        }
        return list;
    }

    private void applyDebuff(DebuffType type, Player player) {
        switch (type) {
            case HEALTH_DOWN:
                if (loss.addHeartLoss(player)) {
                    player.sendMessage("§c체력 칸이 1칸 영구 삭제되었습니다. (남은 체력 칸: " + loss.heartsLeft(player.getUniqueId()) + ")");
                } else {
                    player.sendMessage("§c체력 칸이 더 줄어들 수 없는 상태입니다.");
                }
                break;
            case BIND:
                bind(player);
                break;
            case POISON:
                player.addPotionEffect(new PotionEffect(PotionEffectType.POISON,
                        plugin.getConfig().getInt("settings.poison.duration-seconds", 8) * 20,
                        plugin.getConfig().getInt("settings.poison.amplifier", 1)));
                break;
            case BLINDNESS:
                player.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS,
                        plugin.getConfig().getInt("settings.blindness.duration-seconds", 10) * 20, 0));
                break;
            case HUNGER_DOWN:
                if (loss.addShankLoss(player)) {
                    player.sendMessage("§c배고픔 칸이 1칸 영구 삭제되었습니다. (남은 배고픔 칸: " + loss.shanksLeft(player.getUniqueId()) + ")");
                } else {
                    player.sendMessage("§c배고픔 칸이 더 줄어들 수 없는 상태입니다.");
                }
                break;
            case REVERSE_CONTROLS:
                reverseControls(player);
                break;
        }
    }

    // 태초: 점프맵 시작 지점으로 텔레포트
    private void resetToSpawn(Player player) {
        String worldName = plugin.getConfig().getString("settings.reset.world", "world");
        World world = Bukkit.getWorld(worldName);
        if (world == null) {
            plugin.getLogger().warning("리셋 위치의 월드를 찾을 수 없습니다: " + worldName);
            return;
        }
        Location loc = new Location(world,
                plugin.getConfig().getDouble("settings.reset.x"),
                plugin.getConfig().getDouble("settings.reset.y"),
                plugin.getConfig().getDouble("settings.reset.z"),
                (float) plugin.getConfig().getDouble("settings.reset.yaw"),
                (float) plugin.getConfig().getDouble("settings.reset.pitch"));
        player.teleport(loc);
    }

    // 디버프 제거: 포션 효과 + 구속/조작키 반전 해제 (+ 설정하면 영구 삭제된 칸도 복구)
    private void clearDebuffs(Player player) {
        for (PotionEffect effect : new ArrayList<>(player.getActivePotionEffects())) {
            player.removePotionEffect(effect.getType());
        }
        rootedAnchors.remove(player.getUniqueId());
        releaseReverse(player.getUniqueId(), player);
        if (plugin.getConfig().getBoolean("settings.permanent-loss.restore-on-debuff-remove", false)) {
            loss.restore(player);
        }
    }

    private void knockback(Player player) {
        double strength = plugin.getConfig().getDouble("settings.knockback.strength", 1.5);
        Vector direction = player.getLocation().getDirection().setY(0).normalize().multiply(-strength);
        direction.setY(0.5);
        player.setVelocity(direction);
    }

    // 구속: 일정 시간 위치 고정 (시야 회전은 허용)
    private void bind(Player player) {
        UUID id = player.getUniqueId();
        int seconds = plugin.getConfig().getInt("settings.bind.duration-seconds", 5);

        rootedAnchors.put(id, player.getLocation().clone());

        new BukkitRunnable() {
            @Override
            public void run() {
                rootedAnchors.remove(id);
            }
        }.runTaskLater(plugin, seconds * 20L);
    }

    /**
     * 조작키 반전: 걷기 속도를 음수로 바꿉니다. 마인크래프트는 음수 속도에서 이동 방향이 반대가 되어
     * W 를 누르면 뒤로, A 를 누르면 오른쪽으로 갑니다. (제자리에 묶이는 구속과 다릅니다)
     */
    private void reverseControls(Player player) {
        UUID id = player.getUniqueId();
        int seconds = plugin.getConfig().getInt("settings.reverse-controls.duration-seconds", 8);

        BukkitTask old = reverseTasks.remove(id);
        if (old != null) {
            old.cancel();
        }
        if (!reversedOriginalSpeed.containsKey(id)) {
            float original = player.getWalkSpeed();
            reversedOriginalSpeed.put(id, original > 0f ? original : DEFAULT_WALK_SPEED);
        }
        player.setWalkSpeed(-reversedOriginalSpeed.get(id));

        BukkitTask task = new BukkitRunnable() {
            @Override
            public void run() {
                reverseTasks.remove(id);
                Player p = Bukkit.getPlayer(id);
                releaseReverse(id, p);
            }
        }.runTaskLater(plugin, seconds * 20L);
        reverseTasks.put(id, task);
    }

    /** 조작키 반전을 풀고 원래 걷기 속도로 돌립니다. p 는 접속 중이면 그 플레이어(없으면 null). */
    public void releaseReverse(UUID id, Player p) {
        BukkitTask t = reverseTasks.remove(id);
        if (t != null) {
            t.cancel();
        }
        Float original = reversedOriginalSpeed.remove(id);
        if (original != null && p != null) {
            p.setWalkSpeed(original);
        }
    }

    /** 접속할 때: 이전에 비정상 종료 등으로 걷기 속도가 음수로 남았으면 바로잡습니다. */
    public void fixLeftoverSpeed(Player p) {
        if (p.getWalkSpeed() < 0f && !reversedOriginalSpeed.containsKey(p.getUniqueId())) {
            p.setWalkSpeed(DEFAULT_WALK_SPEED);
        }
    }

    /** 플러그인을 끌 때: 반전 중인 모든 플레이어의 속도를 되돌립니다. */
    public void releaseAll() {
        for (UUID id : new ArrayList<>(reversedOriginalSpeed.keySet())) {
            releaseReverse(id, Bukkit.getPlayer(id));
        }
        rootedAnchors.clear();
    }

    public boolean isRooted(UUID id) {
        return rootedAnchors.containsKey(id);
    }

    public Location getAnchor(UUID id) {
        return rootedAnchors.get(id);
    }

    public boolean isReversed(UUID id) {
        return reversedOriginalSpeed.containsKey(id);
    }
}
