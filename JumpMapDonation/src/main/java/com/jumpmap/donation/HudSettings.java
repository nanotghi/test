package com.jumpmap.donation;

import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.util.UUID;

/** 플레이어별 룰렛 HUD 위치 설정 (왼쪽/가운데/오른쪽, 가장자리 여백, GUI 가로 폭). plugins/JumpMapDonation/hud-settings.yml 에 저장. */
public final class HudSettings {

    public enum Pos { LEFT, CENTER, RIGHT }

    public static final class Setting {
        public Pos pos;
        public int margin;
        public int guiWidth;
    }

    private final JavaPlugin plugin;
    private final File file;
    private final YamlConfiguration yaml;

    public HudSettings(JavaPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "hud-settings.yml");
        this.yaml = YamlConfiguration.loadConfiguration(file);
    }

    public Setting get(Player p) {
        return get(p.getUniqueId());
    }

    public Setting get(UUID id) {
        Setting s = new Setting();
        String base = id.toString();
        Pos def = parse(plugin.getConfig().getString("hud.default-position", "LEFT"), Pos.LEFT);
        s.pos = parse(yaml.getString(base + ".pos"), def);
        s.margin = yaml.getInt(base + ".margin", plugin.getConfig().getInt("hud.margin", 8));
        s.guiWidth = yaml.getInt(base + ".gui-width", plugin.getConfig().getInt("hud.gui-width", 640));
        return s;
    }

    public void setPos(UUID id, Pos pos) {
        yaml.set(id + ".pos", pos.name());
        save();
    }

    public void setMargin(UUID id, int margin) {
        yaml.set(id + ".margin", Math.max(0, Math.min(400, margin)));
        save();
    }

    public void setGuiWidth(UUID id, int width) {
        yaml.set(id + ".gui-width", Math.max(200, Math.min(4000, width)));
        save();
    }

    public static Pos parse(String text, Pos fallback) {
        if (text == null) {
            return fallback;
        }
        switch (text.trim().toLowerCase()) {
            case "left": case "왼쪽": case "좌": return Pos.LEFT;
            case "right": case "오른쪽": case "우": return Pos.RIGHT;
            case "center": case "middle": case "가운데": case "중앙": return Pos.CENTER;
            default: return fallback;
        }
    }

    private void save() {
        try {
            plugin.getDataFolder().mkdirs();
            yaml.save(file);
        } catch (IOException e) {
            plugin.getLogger().warning("hud-settings.yml 저장 실패: " + e.getMessage());
        }
    }
}
