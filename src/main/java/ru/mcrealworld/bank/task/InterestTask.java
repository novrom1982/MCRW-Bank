package ru.mcrealworld.bank.task;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitRunnable;
import ru.mcrealworld.bank.MCRWBankPlugin;
import ru.mcrealworld.bank.model.BankAccount;
import ru.mcrealworld.bank.model.CityBank;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class InterestTask extends BukkitRunnable {
    private final MCRWBankPlugin plugin;

    public InterestTask(MCRWBankPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public void run() {
        double percent = plugin.getConfig().getDouble("account.interest-percent", 0.5);
        double ownerProfitPercent = plugin.getConfig().getDouble("account.owner-profit-percent", 0.1);
        double maxEligible = plugin.getConfig().getDouble("account.interest-max-eligible-balance", 5000000.0);
        double maxBalance = plugin.getConfig().getDouble("account.max-balance", 10000000.0);

        if (percent <= 0.0 && ownerProfitPercent <= 0.0) return;

        List<CityBank> banks = plugin.getBankStorage().getAllBanks();
        if (banks.isEmpty()) return;

        Map<String, Double> ownerProfits = new HashMap<>();
        Map<String, Integer> ownerActiveClients = new HashMap<>();

        for (Player player : Bukkit.getOnlinePlayers()) {
            for (CityBank bank : banks) {
                BankAccount account = plugin.getBankStorage().getAccount(bank.getName(), player.getUniqueId());
                double current = account.getBalance();
                if (current <= 0.0001 || current > maxEligible) {
                    continue;
                }

                // 1. Процент вкладчику (если счёт ещё не упёрся в общий лимит max-balance)
                if (percent > 0.0 && current < maxBalance) {
                    double added = current * (percent / 100.0);
                    double updated = Math.min(maxBalance, current + added);
                    double actualAdded = updated - current;
                    if (actualAdded > 0.0001) {
                        account.setBalance(updated);
                        plugin.getBankStorage().saveAccount(account);

                        plugin.getLangManager().send(player, "account.interest-received", Map.of(
                                "%bank%", bank.getName(),
                                "%amount%", plugin.getLangManager().formatMoney(actualAdded),
                                "%balance%", plugin.getLangManager().formatMoney(updated)
                        ));
                    }
                }

                // 2. Прибыль владельцу банка (если он онлайн и это не его собственный вклад)
                UUID ownerUuid = bank.getOwnerUuid();
                if (ownerProfitPercent > 0.0
                        && ownerUuid != null
                        && !ownerUuid.equals(player.getUniqueId())) {
                    Player owner = Bukkit.getPlayer(ownerUuid);
                    if (owner != null && owner.isOnline()) {
                        double profit = current * (ownerProfitPercent / 100.0);
                        if (profit > 0.0001) {
                            ownerProfits.merge(bank.getName(), profit, Double::sum);
                            ownerActiveClients.merge(bank.getName(), 1, Integer::sum);
                        }
                    }
                }
            }
        }

        // Зачисляем накопленную за час прибыль владельцам банков
        for (CityBank bank : banks) {
            Double totalProfit = ownerProfits.get(bank.getName());
            if (totalProfit == null || totalProfit <= 0.0001) continue;

            UUID ownerUuid = bank.getOwnerUuid();
            if (ownerUuid == null) continue;
            Player owner = Bukkit.getPlayer(ownerUuid);
            if (owner == null || !owner.isOnline()) continue;

            BankAccount ownerAccount = plugin.getBankStorage().getAccount(bank.getName(), ownerUuid);
            double ownerCurrent = ownerAccount.getBalance();
            if (ownerCurrent >= maxBalance) continue;

            double ownerUpdated = Math.min(maxBalance, ownerCurrent + totalProfit);
            double actualOwnerProfit = ownerUpdated - ownerCurrent;
            if (actualOwnerProfit <= 0.0001) continue;

            ownerAccount.setBalance(ownerUpdated);
            plugin.getBankStorage().saveAccount(ownerAccount);

            int clientsCount = ownerActiveClients.getOrDefault(bank.getName(), 1);
            plugin.getLangManager().send(owner, "account.owner-profit-received", Map.of(
                    "%bank%", bank.getName(),
                    "%clients%", String.valueOf(clientsCount),
                    "%amount%", plugin.getLangManager().formatMoney(actualOwnerProfit),
                    "%balance%", plugin.getLangManager().formatMoney(ownerUpdated)
            ));
        }
    }
}
