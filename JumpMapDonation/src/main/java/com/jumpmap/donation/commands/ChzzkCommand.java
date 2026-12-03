package com.jumpmap.donation.commands;

import com.jumpmap.donation.chzzk.ChzzkException;
import com.jumpmap.donation.chzzk.ChzzkManager;
import org.bukkit.ChatColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Arrays;

/**
 * /jmchzzk login | logout | start | stop | status | test <금액> [닉네임] | reload
 */
public class ChzzkCommand implements CommandExecutor {

    private final JavaPlugin plugin;
    private final ChzzkManager manager;

    public ChzzkCommand(JavaPlugin plugin, ChzzkManager manager) {
        this.plugin = plugin;
        this.manager = manager;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            sendUsage(sender);
            return true;
        }

        switch (args[0].toLowerCase()) {
            case "login":
                try {
                    String url = manager.beginLogin(sender);
                    sender.sendMessage(ChatColor.YELLOW + "아래 주소를 이 PC의 브라우저에서 열어 치지직에 로그인하고 권한을 허용하세요 (5분 안에).");
                    sender.sendMessage(ChatColor.AQUA + url);
                } catch (ChzzkException e) {
                    sender.sendMessage(ChatColor.RED + e.getMessage());
                }
                break;
            case "logout":
                sender.sendMessage(manager.logout());
                break;
            case "start":
                sender.sendMessage(manager.startService());
                break;
            case "stop":
                sender.sendMessage(manager.stopService());
                break;
            case "status":
                sender.sendMessage(ChatColor.AQUA + "=== 치지직 연동 상태 ===");
                for (String line : manager.status()) {
                    sender.sendMessage(ChatColor.WHITE + line);
                }
                break;
            case "test":
                handleTest(sender, args);
                break;
            case "reload":
                plugin.reloadConfig();
                manager.init();
                sender.sendMessage(ChatColor.GREEN + "config.yml 을 다시 불러오고 치지직 연동을 다시 준비했습니다.");
                break;
            default:
                sendUsage(sender);
        }
        return true;
    }

    private void handleTest(CommandSender sender, String[] args) {
        if (args.length < 2) {
            sender.sendMessage(ChatColor.RED + "사용법: /jmchzzk test <금액> [후원자닉네임]");
            return;
        }
        int amount;
        try {
            amount = Integer.parseInt(args[1].trim());
        } catch (NumberFormatException e) {
            sender.sendMessage(ChatColor.RED + "금액은 숫자여야 합니다: " + args[1]);
            return;
        }
        String nick = args.length >= 3 ? String.join(" ", Arrays.copyOfRange(args, 2, args.length)) : "테스트";
        sender.sendMessage(ChatColor.GRAY + manager.simulate(amount, nick));
    }

    private void sendUsage(CommandSender sender) {
        sender.sendMessage(ChatColor.YELLOW + "=== 치지직 직접 연동 ===");
        sender.sendMessage(ChatColor.GRAY + "/jmchzzk login " + ChatColor.WHITE + "- 치지직 로그인(최초 1회)");
        sender.sendMessage(ChatColor.GRAY + "/jmchzzk status " + ChatColor.WHITE + "- 연결 상태 확인");
        sender.sendMessage(ChatColor.GRAY + "/jmchzzk start|stop " + ChatColor.WHITE + "- 후원 수신 시작/중지");
        sender.sendMessage(ChatColor.GRAY + "/jmchzzk test <금액> [닉네임] " + ChatColor.WHITE + "- 후원이 온 것처럼 시험");
        sender.sendMessage(ChatColor.GRAY + "/jmchzzk logout " + ChatColor.WHITE + "- 로그인 정보 삭제");
        sender.sendMessage(ChatColor.GRAY + "/jmchzzk reload " + ChatColor.WHITE + "- config.yml 다시 불러오기");
    }
}
