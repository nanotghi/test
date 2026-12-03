package com.jumpmap.donation.commands;

import com.jumpmap.donation.PermanentLossManager;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

/** /jmrestore <all|플레이어> : 영구 삭제된 체력/배고픔 칸을 원래대로 되돌립니다. */
public class RestoreCommand implements CommandExecutor {

    private final PermanentLossManager loss;

    public RestoreCommand(PermanentLossManager loss) {
        this.loss = loss;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length < 1) {
            sender.sendMessage(ChatColor.RED + "사용법: /jmrestore <all|플레이어>");
            return true;
        }
        if (args[0].equalsIgnoreCase("all")) {
            int count = loss.restoreAll(Bukkit.getOnlinePlayers());
            sender.sendMessage(ChatColor.GREEN + "영구 삭제된 칸을 모두 복구했습니다. (기록 " + count + "명, 미접속자는 다음 접속 때 복구)");
            return true;
        }
        Player p = Bukkit.getPlayerExact(args[0]);
        if (p == null) {
            sender.sendMessage(ChatColor.RED + "접속 중인 플레이어가 아닙니다: " + args[0] + " (전체 복구는 /jmrestore all)");
            return true;
        }
        sender.sendMessage(loss.restore(p)
                ? ChatColor.GREEN + p.getName() + " 님의 체력/배고픔 칸을 복구했습니다."
                : ChatColor.YELLOW + p.getName() + " 님은 복구할 칸이 없습니다.");
        return true;
    }
}
