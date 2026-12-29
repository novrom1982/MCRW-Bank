package ru.mcrealworld.bank.hook;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import ru.mcrealworld.bank.MCRWBankPlugin;
import ru.mcrealworld.bank.model.BankAccount;
import ru.mcrealworld.bank.model.CityBank;
import ru.mcrealworld.bank.model.CreditInfo;
import ru.mcrealworld.bank.model.CreditProfile;

import java.util.Locale;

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
        String lower = params.toLowerCase(Locale.ROOT);

        if (lower.startsWith("balance_bank_")) {
            String bankName = params.substring("balance_bank_".length());
            BankAccount acc = plugin.getBankStorage().getAccount(bankName, player.getUniqueId());
            return plugin.getLangManager().formatMoney(acc.getBalance());
        }

        double totalBalance = 0.0;
        for (CityBank bank : plugin.getBankStorage().getAllBanks()) {
            totalBalance += plugin.getBankStorage().getAccount(bank.getName(), player.getUniqueId()).getBalance();
        }

        CreditProfile profile = plugin.getBankStorage().getCreditProfile(player.getUniqueId());

        return switch (lower) {
            case "balance" -> plugin.getLangManager().formatMoney(totalBalance);
            case "balance_raw" -> String.format("%.2f", totalBalance);
            case "credit_limit" -> plugin.getLangManager().formatMoney(
                    plugin.getCreditManager().calculateCreditLimit(player.getUniqueId())
            );
            case "credit_due" -> {
                CreditInfo credit = profile.getActiveCredit();
                if (credit == null) yield plugin.getLangManager().formatMoney(0.0);
                yield plugin.getLangManager().formatMoney(plugin.getCreditManager().getRemainingDue(credit));
            }
            case "credit_bank" -> profile.hasActiveCredit() ? profile.getActiveCredit().getBankName() : "";
            case "has_credit" -> profile.hasActiveCredit() ? "yes" : "no";
            default -> null;
        };
    }
}
