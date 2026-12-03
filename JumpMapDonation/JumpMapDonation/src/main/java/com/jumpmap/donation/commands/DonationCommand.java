package com.jumpmap.donation.commands;

import com.jumpmap.donation.DonationHandler;
import com.jumpmap.donation.PriceManager;
import org.bukkit.ChatColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;

import java.util.Arrays;

/**
 * SSAPI-Minecraft 의 commands.donation.format 에서 호출되는 명령어.
 * 사용법: /jumpmapdonate <플레이어> <금액> [후원자닉네임]  (닉네임에 띄어쓰기가 있어도 됩니다)
 */
public class DonationCommand implements CommandExecutor {

    private final DonationHandler handler;
    private final PriceManager priceManager;

    public DonationCommand(DonationHandler handler, PriceManager priceManager) {
        this.handler = handler;
        this.priceManager = priceManager;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length < 2) {
            sender.sendMessage(ChatColor.RED + "사용법: /jumpmapdonate <플레이어> <금액> [후원자닉네임]");
            return true;
        }

        int amount;
        try {
            amount = Integer.parseInt(args[1].trim());
        } catch (NumberFormatException ex) {
            sender.sendMessage(ChatColor.RED + "금액은 숫자여야 합니다: " + args[1]);
            return true;
        }

        String donatorName = args.length >= 3
                ? String.join(" ", Arrays.copyOfRange(args, 2, args.length))
                : "익명";

        DonationHandler.Outcome outcome = handler.handleCommand(args[0], amount, donatorName);
        switch (outcome.status) {
            case NO_MATCH:
                sender.sendMessage(ChatColor.YELLOW + "금액 " + amount + "원에 해당하는 항목이 없습니다. (match-mode: "
                        + priceManager.getMatchMode() + ")");
                break;
            case NO_TARGET:
                sender.sendMessage(ChatColor.YELLOW + "효과를 받을 플레이어가 없습니다. (접속 중인지, scope 설정을 확인하세요)");
                break;
            case NOT_APPLIED:
                sender.sendMessage(ChatColor.YELLOW + "'" + outcome.item.getDisplayName()
                        + "' 효과를 적용하지 못했습니다. (콘솔 로그 확인)");
                break;
            default:
                break;
        }
        return true;
    }
}
