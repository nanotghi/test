package com.jumpmap.donation.commands;

import com.jumpmap.donation.HudRoulette;
import com.jumpmap.donation.HudSettings;
import org.bukkit.ChatColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** /jmhud — 각자 룰렛 박스 위치를 바꾸는 명령어. */
public class HudCommand implements CommandExecutor, TabCompleter {

    private final HudRoulette hud;

    public HudCommand(HudRoulette hud) {
        this.hud = hud;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player)) {
            sender.sendMessage("플레이어만 사용할 수 있습니다.");
            return true;
        }
        Player p = (Player) sender;
        HudSettings st = hud.getSettings();
        if (args.length == 0) {
            HudSettings.Setting s = st.get(p);
            p.sendMessage(ChatColor.AQUA + "[룰렛 HUD] " + ChatColor.WHITE + "위치=" + s.pos + ", 여백=" + s.margin
                    + ", GUI폭=" + s.guiWidth);
            p.sendMessage(ChatColor.AQUA + "[룰렛 HUD] " + ChatColor.WHITE + "리소스팩: "
                    + (hud.isReady(p) ? ChatColor.GREEN + "적용됨 (박스 룰렛)" : ChatColor.RED + "미적용 (타이틀 룰렛으로 표시됨)"));
            p.sendMessage(ChatColor.GRAY + "/jmhud <왼쪽|가운데|오른쪽> | margin <숫자> | gui <가로폭> | test | pack");
            return true;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "test":
                hud.preview(p);
                return true;
            case "pack":
                hud.sendPack(p);
                p.sendMessage(ChatColor.YELLOW + "리소스팩을 다시 보냈습니다.");
                return true;
            case "margin":
            case "여백":
                if (args.length < 2 || !isInt(args[1])) {
                    p.sendMessage(ChatColor.RED + "사용법: /jmhud margin <0~400>");
                    return true;
                }
                st.setMargin(p.getUniqueId(), Integer.parseInt(args[1]));
                hud.preview(p);
                return true;
            case "gui":
                if (args.length < 2 || !isInt(args[1])) {
                    p.sendMessage(ChatColor.RED + "사용법: /jmhud gui <가로폭>  (1920x1080 + GUI배율3 = 640)");
                    return true;
                }
                st.setGuiWidth(p.getUniqueId(), Integer.parseInt(args[1]));
                hud.preview(p);
                return true;
            default:
                HudSettings.Pos pos = HudSettings.parse(sub, null);
                if (pos == null) {
                    p.sendMessage(ChatColor.RED + "왼쪽 / 가운데 / 오른쪽 중에서 고르세요.");
                    return true;
                }
                st.setPos(p.getUniqueId(), pos);
                p.sendMessage(ChatColor.GREEN + "룰렛 위치를 " + pos + " 로 바꿨습니다.");
                hud.preview(p);
                return true;
        }
    }

    private static boolean isInt(String s) {
        try {
            Integer.parseInt(s);
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> out = new ArrayList<>();
        if (args.length == 1) {
            for (String s : Arrays.asList("왼쪽", "가운데", "오른쪽", "margin", "gui", "test", "pack")) {
                if (s.startsWith(args[0])) {
                    out.add(s);
                }
            }
        }
        return out;
    }
}
