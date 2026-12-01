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

    /**
     * 효과를 적용하고, 방송 메시지에 쓸 "실제로 적용된 효과 이름"을 반환합니다.
     * 적용할 수 없으면 null (예: 켜져 있는 디버프가 하나도 없음).
     */
    public String apply(DonationItem item, Player player) {
        switch (item) {
            case INSTANT_DEATH:
                player.setHealth(0.0);
                return item.getDisplayName();
            case RESET:
                resetToSpawn(player);
                return item.getDisplayName();
            case DEBUFF_REMOVE:
                clearDebuffs(player);
                return item.getDisplayName();
            case DEBUFF:
                DebuffType type = DebuffType.pickRandom(enabledDebuffs(), random);
                if (type == null) {
                    plugin.getLogger().warning("settings.debuffs 에서 켜져 있는 디버프가 없습니다.");
                    return null;
                }
                applyDebuff(type, player);
                return "디버프: " + type.getDisplayName();
            default:
                plugin.getLogger().warning("처리되지 않은 DonationItem: " + item);
                return null;
        }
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
            case KNOCKBACK:
                knockback(player);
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
