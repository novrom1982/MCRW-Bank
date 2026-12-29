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
import ru.mcrealworld.bank.model.CityBank;
import ru.mcrealworld.bank.model.CreditInfo;
import ru.mcrealworld.bank.model.CreditProfile;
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
                plugin.sendAllBanksOverview(player);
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
            case "create" -> handleCreateBank(sender, args);
            case "clients" -> handleClients(sender, args);
            case "balance", "bal" -> {
                if (!(sender instanceof Player player)) {
                    plugin.getLangManager().send(sender, "general.player-only");
                    return true;
                }
                plugin.sendAllBanksOverview(player);
            }
            case "deposit" -> handleRemoteTransfer(sender, args, true);
            case "withdraw" -> handleRemoteTransfer(sender, args, false);
            case "repay" -> handleRepay(sender, args);
            case "confirm" -> handleConfirm(sender, args, true);
            case "cancel" -> handleConfirm(sender, args, false);
            case "set" -> handleAdminSet(sender, args);
            case "forgive" -> handleAdminForgive(sender, args);
            case "collectors" -> handleAdminCollectors(sender, args);
            case "migrate" -> handleAdminMigrate(sender, args);
            case "reload" -> handleAdminReload(sender);
            default -> plugin.getLangManager().send(sender, "admin.usage");
        }
        return true;
    }

    private void handleCreateBank(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            plugin.getLangManager().send(sender, "general.player-only");
            return;
        }
        if (!player.hasPermission("mcrwbank.bank.create")) {
            plugin.getLangManager().send(player, "general.no-permission");
            return;
        }
        if (args.length < 2) {
            plugin.getLangManager().send(player, "admin.usage");
            return;
        }

        CityBank existingOwner = plugin.getBankStorage().getBankByOwner(player.getUniqueId());
        if (existingOwner != null && !player.hasPermission("mcrwbank.admin")) {
            plugin.getLangManager().send(player, "banks.already-owns-bank", Map.of("%bank%", existingOwner.getName()));
            return;
        }

        String name = args[1];
        int minLen = plugin.getConfig().getInt("banks.min-name-length", 3);
        int maxLen = plugin.getConfig().getInt("banks.max-name-length", 14);
        if (name.length() < minLen || name.length() > maxLen || !name.matches("[a-zA-Z0-9_-]+")) {
            plugin.getLangManager().send(player, "banks.invalid-name", Map.of(
                    "%min%", String.valueOf(minLen),
                    "%max%", String.valueOf(maxLen)
            ));
            return;
        }

        if (plugin.getBankStorage().getBank(name) != null) {
            plugin.getLangManager().send(player, "banks.already-exists", Map.of("%bank%", name));
            return;
        }

        plugin.getBankStorage().createBank(name, player.getUniqueId(), player.getName());
        plugin.getLangManager().send(player, "banks.created", Map.of("%bank%", name));
    }

    private void handleClients(CommandSender sender, String[] args) {
        CityBank targetBank = null;
        int page = 1;

        if (args.length >= 2) {
            CityBank byName = plugin.getBankStorage().getBank(args[1]);
            if (byName != null) {
                if (!sender.hasPermission("mcrwbank.admin")
                        && (!(sender instanceof Player p) || !byName.getOwnerUuid().equals(p.getUniqueId()))) {
                    plugin.getLangManager().send(sender, "general.no-permission");
                    return;
                }
                targetBank = byName;
                if (args.length >= 3) {
                    try { page = Math.max(1, Integer.parseInt(args[2])); } catch (NumberFormatException ignored) {}
                }
            } else {
                try { page = Math.max(1, Integer.parseInt(args[1])); } catch (NumberFormatException ignored) {}
            }
        }

        if (targetBank == null) {
            if (!(sender instanceof Player player)) {
                plugin.getLangManager().send(sender, "general.player-only");
                return;
            }
            if (!player.hasPermission("mcrwbank.bank.create") && !player.hasPermission("mcrwbank.admin")) {
                plugin.getLangManager().send(player, "general.no-permission");
                return;
            }
            targetBank = plugin.getBankStorage().getBankByOwner(player.getUniqueId());
            if (targetBank == null) {
                plugin.getLangManager().send(player, "banks.must-create-first");
                return;
            }
        }

        plugin.sendBankClientsPage(sender, targetBank, page);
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
        if (args.length < 3) {
            plugin.getLangManager().send(player, "admin.usage");
            return;
        }

        CityBank bank = plugin.getBankStorage().getBank(args[1]);
        if (bank == null) {
            plugin.getLangManager().send(player, "banks.not-found", Map.of("%bank%", args[1]));
            return;
        }

        double amount;
        if (args[2].equalsIgnoreCase("all")) {
            amount = isDeposit
                    ? plugin.getEconomy().getBalance(player)
                    : plugin.getBankStorage().getAccount(bank.getName(), player.getUniqueId()).getBalance();
        } else {
            try {
                amount = Double.parseDouble(args[2].replace(",", "."));
            } catch (NumberFormatException e) {
                amount = -1.0;
            }
        }

        if (amount <= 0.0001) {
            plugin.getLangManager().send(player, "general.invalid-amount");
            return;
        }

        if (isDeposit) {
            plugin.depositToBank(player, bank, amount);
        } else {
            plugin.withdrawFromBank(player, bank, amount);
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
            plugin.getLangManager().send(sender, "general.confirm-expired");
            return;
        }
        PendingAction action = plugin.consumePendingAction(player.getUniqueId(), args[1]);
        if (action == null || action.isExpired()) {
            plugin.getLangManager().send(sender, "general.confirm-expired");
            return;
        }
        if (!accept) {
            plugin.getLangManager().send(sender, "general.action-cancelled");
            return;
        }

        if (action.getType() == PendingAction.ActionType.DEFAULT_RESET) {
            CreditProfile profile = plugin.getBankStorage().getCreditProfile(player.getUniqueId());
            if (profile.hasActiveCredit()) {
                plugin.getLangManager().send(sender, "default-reset.blocked-active-credit");
                return;
            }
            BankAccount acc = plugin.getBankStorage().getAccount(action.getBankName(), player.getUniqueId());
            acc.setBalance(0.0);
            plugin.getBankStorage().saveAccount(acc);
            plugin.getLangManager().send(player, "default-reset.success", Map.of("%bank%", action.getBankName()));
        } else if (action.getType() == PendingAction.ActionType.CREDIT_TAKE) {
            plugin.getCreditManager().executeConfirmedCredit(player, action);
        }
    }
    private void handleAdminSet(CommandSender sender, String[] args) {
        if (!sender.hasPermission("mcrwbank.admin")) {
            plugin.getLangManager().send(sender, "general.no-permission");
            return;
        }
        if (args.length < 4) {
            plugin.getLangManager().send(sender, "admin.usage");
            return;
        }
        CityBank bank = plugin.getBankStorage().getBank(args[1]);
        if (bank == null) {
            plugin.getLangManager().send(sender, "banks.not-found", Map.of("%bank%", args[1]));
            return;
        }
        OfflinePlayer target = Bukkit.getOfflinePlayer(args[2]);
        double amount;
        try {
            amount = Double.parseDouble(args[3].replace(",", "."));
        } catch (NumberFormatException e) {
            plugin.getLangManager().send(sender, "general.invalid-amount");
            return;
        }
        if (amount < 0.0) {
            plugin.getLangManager().send(sender, "general.invalid-amount");
            return;
        }
        BankAccount acc = plugin.getBankStorage().getAccount(bank.getName(), target.getUniqueId());
        acc.setBalance(amount);
        plugin.getBankStorage().saveAccount(acc);
        plugin.getLangManager().send(sender, "admin.set-balance", Map.of(
                "%bank%", bank.getName(),
                "%player%", target.getName() != null ? target.getName() : args[2],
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
        CreditProfile profile = plugin.getBankStorage().getCreditProfile(target.getUniqueId());
        profile.setActiveCredit(null);
        plugin.getBankStorage().saveCreditProfile(profile);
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
        CreditProfile profile = plugin.getBankStorage().getCreditProfile(target.getUniqueId());
        CreditInfo credit = profile.getActiveCredit();
        int day = (credit != null) ? Math.max(1, credit.getOverdueDays(System.currentTimeMillis())) : 1;
        plugin.getCollectorManager().spawnWaveFor(target, day);
        plugin.getLangManager().send(sender, "admin.collectors-forced", Map.of("%player%", target.getName()));
    }

    private void handleAdminMigrate(CommandSender sender, String[] args) {
        if (!sender.hasPermission("mcrwbank.admin")) {
            plugin.getLangManager().send(sender, "general.no-permission");
            return;
        }
        if (args.length < 2) {
            plugin.getLangManager().send(sender, "admin.usage");
            return;
        }
        CityBank bank = plugin.getBankStorage().getBank(args[1]);
        if (bank == null) {
            plugin.getLangManager().send(sender, "banks.not-found", Map.of("%bank%", args[1]));
            return;
        }
        int[] stats = plugin.getBankStorage().migrateLegacyAccountsToBank(bank.getName());
        plugin.getLangManager().send(sender, "admin.migrate-result", Map.of(
                "%bank%", bank.getName(),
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
            if (sender.hasPermission("mcrwbank.bank.create")) {
                list.addAll(List.of("create", "clients"));
            }
            if (sender.hasPermission("mcrwbank.commands.remote")) {
                list.addAll(List.of("deposit", "withdraw"));
            }
            if (sender.hasPermission("mcrwbank.admin")) {
                list.addAll(List.of("set", "forgive", "collectors", "migrate", "reload"));
            }
            return list.stream().filter(s -> s.startsWith(args[0].toLowerCase(Locale.ROOT))).toList();
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (args.length == 2) {
            if (sub.equals("deposit") || sub.equals("withdraw") || sub.equals("set") || sub.equals("migrate")
                    || (sub.equals("clients") && sender.hasPermission("mcrwbank.admin"))) {
                return plugin.getBankStorage().getAllBanks().stream().map(CityBank::getName).toList();
            }
            if (sub.equals("repay")) {
                return List.of("1000", "10000", "all");
            }
            if (sender.hasPermission("mcrwbank.admin") && (sub.equals("forgive") || sub.equals("collectors"))) {
                return Bukkit.getOnlinePlayers().stream().map(Player::getName).toList();
            }
        }
        if (args.length == 3) {
            if (sub.equals("deposit") || sub.equals("withdraw")) {
                return List.of("1000", "10000", "all");
            }
            if (sub.equals("set") && sender.hasPermission("mcrwbank.admin")) {
                return Bukkit.getOnlinePlayers().stream().map(Player::getName).toList();
            }
        }
        return list;
    }
}
