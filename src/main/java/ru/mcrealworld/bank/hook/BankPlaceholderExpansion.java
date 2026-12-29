package ru.mcrealworld.bank.hook;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import ru.mcrealworld.bank.MCRWBankPlugin;
import ru.mcrealworld.bank.model.BankAccount;
import ru.mcrealworld.bank.model.CreditInfo;

public class BankPlaceholderExpansion extends PlaceholderExpansion {
    private final MCRWBankPlugin plugin;
    private final String identifier;

    public BankPlaceholderExpansion(MCRWBankPlugin plugin, String identifier) {
        this.plugin = plugin;
        this.identifier = identifier;
    }

    @Override
    public @NotNull String getIdentifier() {
        return identifier;
    }

    @Override
    public @NotNull String getAuthor() {
        return "Roman, novrom1982";
    }

    @Override
    public @NotNull String getVersion() {
        return plugin.getPluginMeta().getVersion();
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public @Nullable String onRequest(OfflinePlayer player, @NotNull String params) {
        if (player == null) return "";
        BankAccount account = plugin.getAccountStorage().getAccount(player.getUniqueId());

        return switch (params.toLowerCase()) {
            case "balance" -> plugin.getLangManager().formatMoney(account.getBalance());
            case "balance_raw" -> String.format("%.2f", account.getBalance());
            case "credit_limit" -> plugin.getLangManager().formatMoney(plugin.getCreditManager().calculateCreditLimit(player.getUniqueId()));
            case "credit_due" -> {
                CreditInfo credit = account.getActiveCredit();
                if (credit == null) yield plugin.getLangManager().formatMoney(0.0);
                double due = plugin.getCreditManager().getRemainingDue(credit);
                yield plugin.getLangManager().formatMoney(due);
            }
            case "has_credit" -> account.hasActiveCredit() ? "yes" : "no";
            default -> null;
        };
    }
}

