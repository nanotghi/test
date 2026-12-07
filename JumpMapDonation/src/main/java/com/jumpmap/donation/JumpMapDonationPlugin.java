package com.jumpmap.donation;

import com.jumpmap.donation.chzzk.ChzzkManager;
import com.jumpmap.donation.commands.ChzzkCommand;
import com.jumpmap.donation.commands.DonationCommand;
import com.jumpmap.donation.commands.HudCommand;
import com.jumpmap.donation.commands.PriceAdminCommand;
import com.jumpmap.donation.commands.RestoreCommand;
import org.bukkit.plugin.java.JavaPlugin;

public class JumpMapDonationPlugin extends JavaPlugin {

    private PriceManager priceManager;
    private EffectManager effectManager;
    private PermanentLossManager permanentLossManager;
    private ChzzkManager chzzkManager;

    @Override
    public void onEnable() {
        saveDefaultConfig();

        this.priceManager = new PriceManager(this);
        this.permanentLossManager = new PermanentLossManager(this);
        this.effectManager = new EffectManager(this, permanentLossManager);
        HudRoulette hud = new HudRoulette(this, new HudSettings(this));
        getServer().getPluginManager().registerEvents(hud, this);
        HudCommand hudCommand = new HudCommand(hud);
        getCommand("jmhud").setExecutor(hudCommand);
        getCommand("jmhud").setTabCompleter(hudCommand);
        DonationHandler handler = new DonationHandler(this, priceManager, effectManager, new RouletteAnimator(this, hud));

        getServer().getPluginManager().registerEvents(new PlayerStateListener(this, effectManager, permanentLossManager), this);

        // 1초마다: 시간이 지난 체력/배고픔 칸을 돌려줌
        getServer().getScheduler().runTaskTimer(this, permanentLossManager::tick, 20L, 20L);

        getCommand("jumpmapdonate").setExecutor(new DonationCommand(handler, priceManager));
        getCommand("jmrestore").setExecutor(new RestoreCommand(permanentLossManager));
        getCommand("jmprice").setExecutor(new PriceAdminCommand(this, priceManager));

        this.chzzkManager = new ChzzkManager(this, handler);
        getCommand("jmchzzk").setExecutor(new ChzzkCommand(this, chzzkManager));
        chzzkManager.init();

        getLogger().info("JumpMapDonation 플러그인이 활성화되었습니다.");
    }

    @Override
    public void onDisable() {
        if (chzzkManager != null) {
            chzzkManager.shutdown();
        }
        if (effectManager != null) {
            effectManager.releaseAll();
        }
        getLogger().info("JumpMapDonation 플러그인이 비활성화되었습니다.");
    }
}
