package com.jumpmap.donation;

import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * 리소스팩 기반 룰렛 HUD. 보스바 이름에 리소스팩 글리프(이미지)를 넣어 화면 상단에 박스를 그립니다.
 * 글리프 규칙은 tools/generate_pack.py 와 같아야 합니다.
 */
public final class HudRoulette implements Listener {

    // ---- generate_pack.py 와 같은 값 ----
    static final int ROW = 16;
    static final int STEP = 4;
    static final int CENTER_TOP = 4;
    static final int WINDOW_BASE = 0xE000;
    static final int STATIC_BASE = 0xE100;
    static final int SPACE_BASE = 0xE200;
    static final int BOX_ADVANCE = 193; // 박스 너비 192 + 글리프 간격 1
    static final String[] STATIC_LABELS = {"즉사", "밀치기", "태초", "디버프 제거"};
    static final Key FONT = Key.key("jumpmapdonation", "roulette");

    private final JavaPlugin plugin;
    private final HudSettings settings;
    private final Random random = new Random();
    private final Set<UUID> loaded = new HashSet<>();
    private final Map<UUID, BossBar> bars = new HashMap<>();
    private final Map<UUID, Integer> tokens = new HashMap<>();
    private int tokenSeq;

    public HudRoulette(JavaPlugin plugin, HudSettings settings) {
        this.plugin = plugin;
        this.settings = settings;
    }

    public HudSettings getSettings() {
        return settings;
    }

    public boolean isEnabled() {
        return plugin.getConfig().getBoolean("hud.enabled", true);
    }

    /** 로그용: 이 플레이어가 왜 HUD 룰렛 대상이 아닌지/맞는지. */
    public String describe(Player p) {
        return p.getName() + "[hud.enabled=" + isEnabled()
                + ", 팩적용확인=" + loaded.contains(p.getUniqueId())
                + ", assume-loaded=" + plugin.getConfig().getBoolean("hud.assume-loaded", false) + "]";
    }

    /** 이 플레이어에게 HUD 룰렛을 보여줄 수 있는지 (리소스팩 적용 확인됨). */
    public boolean isReady(Player p) {
        return isEnabled() && p.isOnline()
                && (plugin.getConfig().getBoolean("hud.assume-loaded", false) || loaded.contains(p.getUniqueId()));
    }

    // ------------------------------------------------------------------ 리소스팩 전달

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        sendPack(e.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        UUID id = e.getPlayer().getUniqueId();
        loaded.remove(id);
        bars.remove(id);
        tokens.remove(id);
    }

    @EventHandler
    public void onStatus(PlayerResourcePackStatusEvent e) {
        UUID id = e.getPlayer().getUniqueId();
        switch (e.getStatus()) {
            case SUCCESSFULLY_LOADED:
                loaded.add(id);
                break;
            case DECLINED:
            case FAILED_DOWNLOAD:
            case FAILED_RELOAD:
            case INVALID_URL:
            case DISCARDED:
                loaded.remove(id);
                break;
            default:
                break;
        }
    }

    public void sendPack(Player p) {
        String url = plugin.getConfig().getString("hud.resource-pack.url", "");
        String sha1 = plugin.getConfig().getString("hud.resource-pack.sha1", "");
        if (!isEnabled() || url == null || url.isEmpty() || sha1 == null || sha1.length() != 40) {
            return;
        }
        byte[] hash = new byte[20];
        for (int i = 0; i < 20; i++) {
            hash[i] = (byte) Integer.parseInt(sha1.substring(i * 2, i * 2 + 2), 16);
        }
        UUID packId = UUID.nameUUIDFromBytes(("jumpmapdonation:" + url).getBytes(StandardCharsets.UTF_8));
        Component prompt = Component.text(plugin.getConfig().getString("hud.resource-pack.prompt",
                "후원 룰렛 화면 표시용 리소스팩입니다."));
        p.setResourcePack(packId, url, hash, prompt, plugin.getConfig().getBoolean("hud.resource-pack.required", false));
    }

    // ------------------------------------------------------------------ 표시

    /** 결과가 정해진 룰렛을 돌립니다. resultIndex = DebuffType 순서(스트립 줄 번호). totalTicks 뒤에 결과에서 멈춥니다. */
    public void spin(List<UUID> ids, int resultIndex, int totalTicks, boolean sound) {
        final int rows = DebuffType.values().length;
        final int loop = rows * ROW;
        final int target = Math.floorMod(resultIndex * ROW - CENTER_TOP, loop);
        final int start = random.nextInt(loop / STEP) * STEP;
        final int turns = Math.max(2, totalTicks / 25);
        final int distance = turns * loop + Math.floorMod(target - start, loop);
        final int total = Math.max(1, totalTicks);
        final int token = ++tokenSeq;
        for (UUID id : ids) {
            tokens.put(id, token);
        }
        final int[] tick = {0};
        final int[] lastRow = {Integer.MIN_VALUE};
        final BukkitTask[] holder = new BukkitTask[1];
        holder[0] = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            double x = Math.min(1.0, tick[0] / (double) total);
            double eased = 1.0 - Math.pow(1.0 - x, 3);
            int pos = tick[0] >= total ? distance : (int) (Math.round(distance * eased / STEP) * STEP);
            int s = Math.floorMod(start + pos, loop);
            String glyph = String.valueOf((char) (WINDOW_BASE + s / STEP));
            boolean tickSound = sound && Math.floorDiv(start + pos, ROW) != lastRow[0];
            lastRow[0] = Math.floorDiv(start + pos, ROW);
            for (UUID id : ids) {
                Player p = Bukkit.getPlayer(id);
                if (p == null || !isReady(p)) {
                    continue;
                }
                show(p, glyph);
                if (tickSound && tick[0] < total) {
                    p.playSound(p.getLocation(), "minecraft:block.note_block.hat", 0.5f, 1.4f);
                }
                if (tick[0] == total && sound) {
                    p.playSound(p.getLocation(), "minecraft:entity.player.levelup", 0.8f, 1.0f);
                }
            }
            if (tick[0] >= total) {
                holder[0].cancel();
                hideLater(ids, token, RouletteAnimator.HOLD_TICKS);
            }
            tick[0]++;
        }, 0L, 1L);
    }

    /** /jmhud test: 위치 확인용으로 3초간 박스를 보여줍니다. */
    public void preview(Player p) {
        int token = ++tokenSeq;
        tokens.put(p.getUniqueId(), token);
        show(p, String.valueOf((char) (STATIC_BASE + 3)));
        hideLater(java.util.Collections.singletonList(p.getUniqueId()), token, 60);
    }

    private void hideLater(Collection<UUID> ids, int token, int delay) {
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            for (UUID id : ids) {
                Integer cur = tokens.get(id);
                if (cur != null && cur == token) {
                    Player p = Bukkit.getPlayer(id);
                    BossBar bar = bars.remove(id);
                    if (p != null && bar != null) {
                        p.hideBossBar(bar);
                    }
                    tokens.remove(id);
                }
            }
        }, delay);
    }

    private void show(Player p, String glyph) {
        Component name = compose(p, glyph);
        BossBar bar = bars.get(p.getUniqueId());
        if (bar == null) {
            bar = BossBar.bossBar(name, 0f, BossBar.Color.WHITE, BossBar.Overlay.PROGRESS);
            bars.put(p.getUniqueId(), bar);
            p.showBossBar(bar);
        } else {
            bar.name(name);
        }
    }

    /** 보스바 제목은 화면 가운데 정렬이라, 공백 글리프로 왼쪽/오른쪽 끝으로 밀어 줍니다. */
    Component compose(Player p, String glyph) {
        HudSettings.Setting s = settings.get(p);
        int total = Math.max(BOX_ADVANCE, s.guiWidth - 2 * s.margin);
        int pad = total - BOX_ADVANCE;
        int left = 0;
        int right = 0;
        if (s.pos == HudSettings.Pos.LEFT) {
            right = pad;
        } else if (s.pos == HudSettings.Pos.RIGHT) {
            left = pad;
        }
        StringBuilder sb = new StringBuilder();
        appendSpace(sb, left);
        sb.append(glyph);
        appendSpace(sb, right);
        return Component.text(sb.toString()).font(FONT);
    }

    static void appendSpace(StringBuilder sb, int width) {
        for (int b = 10; b >= 0; b--) {
            while (width >= (1 << b)) {
                sb.append((char) (SPACE_BASE + b));
                width -= 1 << b;
            }
        }
    }
}
