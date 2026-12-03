package com.jumpmap.donation;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.function.Consumer;

public class EffectManager {

    private final JavaPlugin plugin;
    private final Random random = new Random();

    // 구속된 플레이어의 고정 좌표
    private final Map<UUID, Location> rootedAnchors = new HashMap<>();
    // 조작키 반전이 적용 중인 플레이어
    private final Map<UUID, Boolean> reversedPlayers = new HashMap<>();

    public EffectManager(JavaPlugin plugin) {
        this.plugin = plugin;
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
                // 체력 1칸 = 2 HP
                player.setHealth(Math.max(0.0, player.getHealth() - 2.0));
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
                // 배고픔 1칸 = 2 food point
                player.setFoodLevel(Math.max(0, player.getFoodLevel() - 2));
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

    // 디버프 제거: 포션 효과 + 구속/조작키 반전 상태 해제
    private void clearDebuffs(Player player) {
        for (PotionEffect effect : new ArrayList<>(player.getActivePotionEffects())) {
            player.removePotionEffect(effect.getType());
        }
        rootedAnchors.remove(player.getUniqueId());
        reversedPlayers.remove(player.getUniqueId());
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

    // 조작키 반전: 수평 이동 방향 반전
    private void reverseControls(Player player) {
        UUID id = player.getUniqueId();
        int seconds = plugin.getConfig().getInt("settings.reverse-controls.duration-seconds", 8);

        reversedPlayers.put(id, true);

        new BukkitRunnable() {
            @Override
            public void run() {
                reversedPlayers.remove(id);
            }
        }.runTaskLater(plugin, seconds * 20L);
    }

    public boolean isRooted(UUID id) {
        return rootedAnchors.containsKey(id);
    }

    public Location getAnchor(UUID id) {
        return rootedAnchors.get(id);
    }

    public boolean isReversed(UUID id) {
        return reversedPlayers.containsKey(id);
    }
}
