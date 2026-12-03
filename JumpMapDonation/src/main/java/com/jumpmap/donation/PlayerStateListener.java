package com.jumpmap.donation;

import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.UUID;

public class PlayerStateListener implements Listener {

    private final JavaPlugin plugin;
    private final EffectManager effectManager;
    private final PermanentLossManager loss;

    public PlayerStateListener(JavaPlugin plugin, EffectManager effectManager, PermanentLossManager loss) {
        this.plugin = plugin;
        this.effectManager = effectManager;
        this.loss = loss;
    }

    // 구속: 좌표 이동은 막고 시야 회전만 허용
    @EventHandler
    public void onMove(PlayerMoveEvent event) {
        Player player = event.getPlayer();
        UUID id = player.getUniqueId();
        if (event.getTo() == null || !effectManager.isRooted(id)) {
            return;
        }
        Location anchor = effectManager.getAnchor(id);
        Location to = event.getTo();

        boolean moved = anchor.getX() != to.getX()
                || anchor.getY() != to.getY()
                || anchor.getZ() != to.getZ();

        if (moved) {
            Location fixed = anchor.clone();
            fixed.setYaw(to.getYaw());
            fixed.setPitch(to.getPitch());
            event.setTo(fixed);
        }
    }

    // 조작키 반전: 플레이어가 움직인 수평 변위를 뒤집어서 누른 방향의 반대로 가게 함 (공중 포함)
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onReverseMove(PlayerMoveEvent event) {
        Player player = event.getPlayer();
        UUID id = player.getUniqueId();
        Location to = event.getTo();
        if (to == null || !effectManager.isReversed(id) || effectManager.isRooted(id)
                || player.isInsideVehicle() || player.isFlying() || player.isGliding()) {
            return;
        }
        Location from = event.getFrom();
        double dx = to.getX() - from.getX();
        double dz = to.getZ() - from.getZ();
        // 이동이 없거나(시야만 회전), 텔레포트 급의 큰 이동이면 건드리지 않음
        if ((dx == 0.0 && dz == 0.0) || dx * dx + dz * dz > 25.0) {
            return;
        }
        Location reversedTo = to.clone();
        reversedTo.setX(from.getX() - dx);
        reversedTo.setZ(from.getZ() - dz);
        // 반대쪽이 벽이면 제자리에 멈춤 (블록 속으로 끼지 않게)
        if (!reversedTo.getBlock().isPassable()
                || !reversedTo.clone().add(0, 1, 0).getBlock().isPassable()) {
            reversedTo.setX(from.getX());
            reversedTo.setZ(from.getZ());
        }
        event.setTo(reversedTo);
    }

    // 연대 사망: 한 명이 죽으면 서버에 있는 나머지 플레이어도 같이 죽음
    private boolean chainDeath = false;

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(PlayerDeathEvent event) {
        if (chainDeath || !plugin.getConfig().getBoolean("settings.shared-death.enabled", false)) {
            return;
        }
        Player dead = event.getEntity();
        if (!isSharedDeathMember(dead)) {
            return;
        }
        chainDeath = true; // 연쇄로 죽는 사람의 사망 이벤트가 또 연쇄를 일으키지 않도록
        try {
            for (Player other : Bukkit.getOnlinePlayers()) {
                if (other.equals(dead) || other.isDead() || !isSharedDeathMember(other)) {
                    continue;
                }
                other.sendMessage("§c" + dead.getName() + "님이 사망하여 함께 사망합니다!");
                other.setHealth(0.0);
            }
        } finally {
            chainDeath = false;
        }
    }

    /** 제외 목록(scope.exclude-players)과 관전 모드 플레이어는 연대 사망에 참여하지 않습니다. */
    private boolean isSharedDeathMember(Player p) {
        if (p.getGameMode() == GameMode.SPECTATOR) {
            return false;
        }
        for (String name : plugin.getConfig().getStringList("scope.exclude-players")) {
            if (name.equalsIgnoreCase(p.getName())) {
                return false;
            }
        }
        return true;
    }

    // 접속할 때: 영구 삭제된 칸 다시 적용 + 남아 있는 음수 속도 바로잡기
    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        effectManager.fixLeftoverSpeed(p);
        loss.apply(p);
    }

    // 부활: 최대 체력/배고픔이 초기화될 수 있어서 한 틱 뒤에 다시 적용
    @EventHandler
    public void onRespawn(PlayerRespawnEvent event) {
        Player p = event.getPlayer();
        Bukkit.getScheduler().runTask(plugin, () -> loss.apply(p));
    }

    // 나갈 때: 조작키 반전 해제
    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Player p = event.getPlayer();
        effectManager.releaseReverse(p.getUniqueId(), p);
    }

    // 배고픔 칸을 잃은 플레이어는 배고픔 수치가 상한(20 - 2*잃은 칸)을 넘지 못하게
    @EventHandler
    public void onFoodChange(FoodLevelChangeEvent event) {
        if (!(event.getEntity() instanceof Player)) {
            return;
        }
        int cap = loss.foodCap(event.getEntity().getUniqueId());
        if (cap < 20 && event.getFoodLevel() > cap) {
            event.setFoodLevel(cap);
        }
    }
}
