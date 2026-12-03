package com.jumpmap.donation;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.FoodLevelChangeEvent;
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

    // 나갈 때: 조작키 반전 속도가 플레이어 데이터에 남지 않도록 원래대로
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
