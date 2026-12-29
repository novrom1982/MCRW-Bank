package ru.mcrealworld.bank.task;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitRunnable;
import ru.mcrealworld.bank.MCRWBankPlugin;
import ru.mcrealworld.bank.model.BankAccount;
import ru.mcrealworld.bank.model.CityBank;

import java.util.List;
import java.util.Map;

public class InterestTask extends BukkitRunnable {
    private final MCRWBankPlugin plugin;

    public InterestTask(MCRWBankPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public void run() {
        double percent = plugin.getConfig().getDouble("account.interest-percent", 0.5);
        double maxEligible = plugin.getConfig().getDouble("account.interest-max-eligible-balance", 5000000.0);
        double maxBalance = plugin.getConfig().getDouble("account.max-balance", 10000000.0);

        if (percent <= 0.0) return;

        List<CityBank> banks = plugin.getBankStorage().getAllBanks();
        if (banks.isEmpty()) return;

        for (Player player : Bukkit.getOnlinePlayers()) {
            for (CityBank bank : banks) {
                BankAccount account = plugin.getBankStorage().getAccount(bank.getName(), player.getUniqueId());
                double current = account.getBalance();
                if (current <= 0.0001 || current > maxEligible || current >= maxBalance) {
                    continue;
                }

                double added = current * (percent / 100.0);
                double updated = Math.min(maxBalance, current + added);
                double actualAdded = updated - current;
                if (actualAdded <= 0.0001) continue;

                account.setBalance(updated);
                plugin.getBankStorage().saveAccount(account);

                plugin.getLangManager().send(player, "account.interest-received", Map.of(
                        "%bank%", bank.getName(),
                        "%amount%", plugin.getLangManager().formatMoney(actualAdded),
                        "%balance%", plugin.getLangManager().formatMoney(updated)
                ));
            }
        }
    }
}
