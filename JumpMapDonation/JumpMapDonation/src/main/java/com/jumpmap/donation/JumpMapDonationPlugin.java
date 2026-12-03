package com.jumpmap.donation;

import com.jumpmap.donation.chzzk.ChzzkManager;
import com.jumpmap.donation.commands.ChzzkCommand;
import com.jumpmap.donation.commands.DonationCommand;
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
        DonationHandler handler = new DonationHandler(this, priceManager, effectManager);

        getServer().getPluginManager().registerEvents(new PlayerStateListener(this, effectManager, permanentLossManager), this);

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
