package com.jumpmap.donation.commands;

import com.jumpmap.donation.chzzk.ChzzkException;
import com.jumpmap.donation.chzzk.ChzzkHub;
import com.jumpmap.donation.chzzk.ChzzkManager;
import org.bukkit.ChatColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Arrays;

/**
 * /jmchzzk login <이름> | logincode <이름> <주소> | logout <이름> | start [이름] | stop [이름]
 *          | status | test <금액> [닉네임] | reload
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
                if (args.length < 2) {
                    sender.sendMessage(ChatColor.RED + "사용법: /jmchzzk login <이름>   (예: /jmchzzk login 철수)");
                    break;
                }
                try {
                    ChzzkHub.Login login = manager.beginLogin(sender, args[1]);
                    sender.sendMessage(ChatColor.YELLOW + "[" + args[1] + "] 아래 주소를 브라우저에서 열어 그 스트리머의 치지직 계정으로 로그인하고 권한을 허용하세요 (15분 안에).");
                    sender.sendMessage(ChatColor.AQUA + login.url);
                    if (login.localCallbackError == null) {
                        sender.sendMessage(ChatColor.GRAY + "- 이 PC의 브라우저에서 열면 자동으로 완료됩니다.");
                    } else {
                        sender.sendMessage(ChatColor.GRAY + "- " + login.localCallbackError);
                    }
                    sender.sendMessage(ChatColor.GRAY + "- 다른 PC에서 로그인했다면: 로그인 후 열린(안 열려도 됨) 페이지의 주소창 주소를 전부 복사해서");
                    sender.sendMessage(ChatColor.GRAY + "  /jmchzzk logincode " + args[1] + " <복사한 주소>  를 실행하세요.");
                } catch (ChzzkException e) {
                    sender.sendMessage(ChatColor.RED + e.getMessage());
                }
                break;
            case "logincode":
                if (args.length < 3) {
                    sender.sendMessage(ChatColor.RED + "사용법: /jmchzzk logincode <이름> <로그인 후 주소창의 주소>");
                    break;
                }
                try {
                    manager.loginCode(sender, args[1], args[2]);
                    sender.sendMessage(ChatColor.GRAY + "로그인 처리 중...");
                } catch (ChzzkException e) {
                    sender.sendMessage(ChatColor.RED + e.getMessage());
                }
                break;
            case "logout":
                if (args.length < 2) {
                    sender.sendMessage(ChatColor.RED + "사용법: /jmchzzk logout <이름>");
                    break;
                }
                sender.sendMessage(manager.logout(args[1]));
                break;
            case "start":
                sender.sendMessage(manager.start(args.length >= 2 ? args[1] : null));
                break;
            case "stop":
                sender.sendMessage(manager.stop(args.length >= 2 ? args[1] : null));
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
        sender.sendMessage(ChatColor.YELLOW + "=== 치지직 직접 연동 (여러 스트리머) ===");
        sender.sendMessage(ChatColor.GRAY + "/jmchzzk login <이름> " + ChatColor.WHITE + "- 스트리머 계정 로그인(계정마다 1회)");
        sender.sendMessage(ChatColor.GRAY + "/jmchzzk logincode <이름> <주소> " + ChatColor.WHITE + "- 다른 PC에서 로그인한 경우 주소로 마무리");
        sender.sendMessage(ChatColor.GRAY + "/jmchzzk status " + ChatColor.WHITE + "- 계정별 연결 상태");
        sender.sendMessage(ChatColor.GRAY + "/jmchzzk start|stop [이름] " + ChatColor.WHITE + "- 후원 수신 시작/중지 (이름 없으면 전체)");
        sender.sendMessage(ChatColor.GRAY + "/jmchzzk logout <이름> " + ChatColor.WHITE + "- 그 계정의 로그인 정보 삭제");
        sender.sendMessage(ChatColor.GRAY + "/jmchzzk test <금액> [닉네임] " + ChatColor.WHITE + "- 후원이 온 것처럼 시험");
        sender.sendMessage(ChatColor.GRAY + "/jmchzzk reload " + ChatColor.WHITE + "- config.yml 다시 불러오기");
    }
}
