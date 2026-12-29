package ru.mcrealworld.bank.command;

import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import ru.mcrealworld.bank.MCRWBankPlugin;
import ru.mcrealworld.bank.model.BankAccount;
import ru.mcrealworld.bank.model.CreditInfo;
import ru.mcrealworld.bank.model.PendingAction;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class BankCommand implements CommandExecutor, TabCompleter {
    private final MCRWBankPlugin plugin;

    public BankCommand(MCRWBankPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command,
                             @NotNull String label, @NotNull String[] args) {
        if (args.length == 0) {
            if (sender instanceof Player player) {
                plugin.sendBalanceOverview(player);
            } else {
                plugin.getLangManager().send(sender, "admin.usage");
            }
            return true;
        }

        String sub = args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "help" -> plugin.getLangManager().send(sender, "admin.usage");
            case "info" -> plugin.getLangManager().send(sender, "info-message");
            case "creditinfo" -> plugin.getLangManager().send(sender, "credit-info-message");
            case "balance", "bal" -> {
                if (!(sender instanceof Player player)) {
                    plugin.getLangManager().send(sender, "general.player-only");
                    return true;
                }
                plugin.sendBalanceOverview(player);
            }
            case "deposit" -> handleRemoteTransfer(sender, args, true);
            case "withdraw" -> handleRemoteTransfer(sender, args, false);
            case "repay" -> handleRepay(sender, args);
            case "confirm" -> handleConfirm(sender, args, true);
            case "cancel" -> handleConfirm(sender, args, false);
            case "set" -> handleAdminSet(sender, args);
            case "forgive" -> handleAdminForgive(sender, args);
            case "collectors" -> handleAdminCollectors(sender, args);
            case "import" -> handleAdminImport(sender);
            case "reload" -> handleAdminReload(sender);
            default -> plugin.getLangManager().send(sender, "admin.usage");
        }
        return true;
    }

    private void handleRemoteTransfer(CommandSender sender, String[] args, boolean isDeposit) {
        if (!(sender instanceof Player player)) {
            plugin.getLangManager().send(sender, "general.player-only");
            return;
        }
        if (!player.hasPermission("mcrwbank.commands.remote")) {
            plugin.getLangManager().send(player, "general.no-permission");
            return;
        }
        if (args.length < 2) {
            plugin.getLangManager().send(player, "general.invalid-amount");
            return;
        }

        double amount;
        if (args[1].equalsIgnoreCase("all")) {
            if (isDeposit) {
                amount = plugin.getEconomy().getBalance(player);
            } else {
                amount = plugin.getAccountStorage().getAccount(player.getUniqueId()).getBalance();
            }
        } else {
            try {
                amount = Double.parseDouble(args[1].replace(",", "."));
            } catch (NumberFormatException e) {
                amount = -1.0;
            }
        }

        if (amount <= 0.0001) {
            plugin.getLangManager().send(player, "general.invalid-amount");
            return;
        }

        if (isDeposit) {
            plugin.depositToBank(player, amount);
        } else {
            plugin.withdrawFromBank(player, amount);
        }
    }

    private void handleRepay(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            plugin.getLangManager().send(sender, "general.player-only");
            return;
        }
        Double requested = null;
        if (args.length >= 2 && !args[1].equalsIgnoreCase("all")) {
            try {
                requested = Double.parseDouble(args[1].replace(",", "."));
            } catch (NumberFormatException e) {
                plugin.getLangManager().send(player, "general.invalid-amount");
                return;
            }
        }
        plugin.getCreditManager().repayCredit(player, requested);
    }


    private void handleConfirm(CommandSender sender, String[] args, boolean accept) {
        if (!(sender instanceof Player player)) {
            plugin.getLangManager().send(sender, "general.player-only");
            return;
        }
        if (args.length < 2) {
            plugin.getLangManager().send(player, "general.confirm-expired");
            return;
        }
        PendingAction action = plugin.consumePendingAction(player.getUniqueId(), args[1]);
        if (action == null || action.isExpired()) {
            plugin.getLangManager().send(player, "general.confirm-expired");
            return;
        }
        if (!accept) {
            plugin.getLangManager().send(player, "general.action-cancelled");
            return;
        }

        if (action.getType() == PendingAction.ActionType.DEFAULT_RESET) {
            BankAccount acc = plugin.getAccountStorage().getAccount(player.getUniqueId());
            if (acc.hasActiveCredit()) {
                plugin.getLangManager().send(player, "default-reset.blocked-active-credit");
                return;
            }
            acc.setBalance(0.0);
            plugin.getAccountStorage().saveAccount(acc);
            plugin.getLangManager().send(player, "default-reset.success");
        } else if (action.getType() == PendingAction.ActionType.CREDIT_TAKE) {
            plugin.getCreditManager().executeConfirmedCredit(player, action);
        }
    }

    private void handleAdminSet(CommandSender sender, String[] args) {
        if (!sender.hasPermission("mcrwbank.admin")) {
            plugin.getLangManager().send(sender, "general.no-permission");
            return;
        }
        if (args.length < 3) {
            plugin.getLangManager().send(sender, "admin.usage");
            return;
        }
        OfflinePlayer target = Bukkit.getOfflinePlayer(args[1]);
        double amount;
        try {
            amount = Double.parseDouble(args[2].replace(",", "."));
        } catch (NumberFormatException e) {
            plugin.getLangManager().send(sender, "general.invalid-amount");
            return;
        }
        if (amount < 0.0) {
            plugin.getLangManager().send(sender, "general.invalid-amount");
            return;
        }
        BankAccount acc = plugin.getAccountStorage().getAccount(target.getUniqueId());
        acc.setBalance(amount);
        plugin.getAccountStorage().saveAccount(acc);
        plugin.getLangManager().send(sender, "admin.set-balance", Map.of(
                "%player%", target.getName() != null ? target.getName() : args[1],
                "%balance%", plugin.getLangManager().formatMoney(acc.getBalance())
        ));
    }

    private void handleAdminForgive(CommandSender sender, String[] args) {
        if (!sender.hasPermission("mcrwbank.admin")) {
            plugin.getLangManager().send(sender, "general.no-permission");
            return;
        }
        if (args.length < 2) {
            plugin.getLangManager().send(sender, "admin.usage");
            return;
        }
        OfflinePlayer target = Bukkit.getOfflinePlayer(args[1]);
        BankAccount acc = plugin.getAccountStorage().getAccount(target.getUniqueId());
        acc.setActiveCredit(null);
        plugin.getAccountStorage().saveAccount(acc);
        plugin.getCollectorManager().clearDebtorState(target.getUniqueId());
        plugin.getLangManager().send(sender, "admin.forgive-success", Map.of(
                "%player%", target.getName() != null ? target.getName() : args[1]
        ));
    }

    private void handleAdminCollectors(CommandSender sender, String[] args) {
        if (!sender.hasPermission("mcrwbank.admin")) {
            plugin.getLangManager().send(sender, "general.no-permission");
            return;
        }
        if (args.length < 2) {
            plugin.getLangManager().send(sender, "admin.usage");
            return;
        }
        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null) {
            plugin.getLangManager().send(sender, "general.player-not-found", Map.of("%player%", args[1]));
            return;
        }
        BankAccount acc = plugin.getAccountStorage().getAccount(target.getUniqueId());
        CreditInfo credit = acc.getActiveCredit();
        int day = (credit != null) ? Math.max(1, credit.getOverdueDays(System.currentTimeMillis())) : 1;
        plugin.getCollectorManager().spawnWaveFor(target, day);
        plugin.getLangManager().send(sender, "admin.collectors-forced", Map.of("%player%", target.getName()));
    }

    private void handleAdminImport(CommandSender sender) {
        if (!sender.hasPermission("mcrwbank.admin")) {
            plugin.getLangManager().send(sender, "general.no-permission");
            return;
        }
        int[] stats = plugin.getAccountStorage().importFromOldFolder();
        plugin.getLangManager().send(sender, "admin.import-result", Map.of(
                "%imported%", String.valueOf(stats[0]),
                "%skipped%", String.valueOf(stats[1]),
                "%existing%", String.valueOf(stats[2])
        ));
    }

    private void handleAdminReload(CommandSender sender) {
        if (!sender.hasPermission("mcrwbank.admin")) {
            plugin.getLangManager().send(sender, "general.no-permission");
            return;
        }
        plugin.reloadPlugin();
        plugin.getLangManager().send(sender, "general.reloaded");
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command,
                                      @NotNull String alias, @NotNull String[] args) {
        List<String> list = new ArrayList<>();
        if (args.length == 1) {
            list.addAll(List.of("balance", "info", "creditinfo", "repay", "help"));
            if (sender.hasPermission("mcrwbank.commands.remote")) {
                list.addAll(List.of("deposit", "withdraw"));
            }
            if (sender.hasPermission("mcrwbank.admin")) {
                list.addAll(List.of("set", "forgive", "collectors", "import", "reload"));
            }
            return list.stream().filter(s -> s.startsWith(args[0].toLowerCase(Locale.ROOT))).toList();
        }
        if (args.length == 2) {
            String sub = args[0].toLowerCase(Locale.ROOT);
            if (sub.equals("deposit") || sub.equals("withdraw") || sub.equals("repay")) {
                return List.of("1000", "10000", "all");
            }
            if (sender.hasPermission("mcrwbank.admin")
                    && (sub.equals("set") || sub.equals("forgive") || sub.equals("collectors"))) {
                return Bukkit.getOnlinePlayers().stream().map(Player::getName).toList();
            }
        }
        return list;
    }
}


