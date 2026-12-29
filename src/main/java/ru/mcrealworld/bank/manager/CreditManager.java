package ru.mcrealworld.bank.manager;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import ru.mcrealworld.bank.MCRWBankPlugin;
import ru.mcrealworld.bank.model.BankAccount;
import ru.mcrealworld.bank.model.CityBank;
import ru.mcrealworld.bank.model.CreditInfo;
import ru.mcrealworld.bank.model.CreditProfile;
import ru.mcrealworld.bank.model.PendingAction;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Map;
import java.util.UUID;

public class CreditManager {
    private final MCRWBankPlugin plugin;

    public CreditManager(MCRWBankPlugin plugin) {
        this.plugin = plugin;
    }

    public double calculateCreditLimit(UUID uuid) {
        double base = plugin.getConfig().getDouble("credit.base-limit", 10000.0);
        double max = plugin.getConfig().getDouble("credit.max-limit", 250000.0);
        double statsBonus = plugin.getStatsHook().calculateStatsBonus(uuid);
        CreditProfile profile = plugin.getBankStorage().getCreditProfile(uuid);
        double historyBonus = profile.getRepaidCreditsCount()
                * plugin.getConfig().getDouble("credit.bonus-per-repaid-credit", 5000.0);
        return Math.min(max, base + statsBonus + historyBonus);
    }

    public double getRemainingDue(CreditInfo credit) {
        boolean minOneDay = plugin.getConfig().getBoolean("credit.min-one-day-interest", true);
        double penalty = plugin.getConfig().getDouble("credit.overdue-daily-penalty-percent", 2.0);
        return credit.getRemainingDue(System.currentTimeMillis(), minOneDay, penalty);
    }

    public void executeConfirmedCredit(Player borrower, PendingAction action) {
        CreditProfile profile = plugin.getBankStorage().getCreditProfile(borrower.getUniqueId());
        if (profile.hasActiveCredit()) {
            CreditInfo existing = profile.getActiveCredit();
            double due = getRemainingDue(existing);
            plugin.getLangManager().send(borrower, "credit.already-active", Map.of(
                    "%bank%", existing.getBankName(),
                    "%total_due%", plugin.getLangManager().formatMoney(due)
            ));
            return;
        }

        CityBank bank = plugin.getBankStorage().getBank(action.getBankName());
        if (bank == null) {
            plugin.getLangManager().send(borrower, "signs.broken-sign-data");
            return;
        }

        double amount = action.getAmount();
        double limit = calculateCreditLimit(borrower.getUniqueId());
        if (amount > limit + 0.0001) {
            plugin.getLangManager().send(borrower, "credit.exceeds-limit", Map.of(
                    "%amount%", plugin.getLangManager().formatMoney(amount),
                    "%limit%", plugin.getLangManager().formatMoney(limit)
            ));
            return;
        }

        BankAccount lenderAcc = plugin.getBankStorage().getAccount(bank.getName(), bank.getOwnerUuid());
        if (lenderAcc.getBalance() < amount) {
            plugin.getLangManager().send(borrower, "credit.lender-no-funds", Map.of(
                    "%bank%", bank.getName(),
                    "%lender%", bank.getOwnerName(),
                    "%amount%", plugin.getLangManager().formatMoney(amount)
            ));
            return;
        }

        lenderAcc.setBalance(lenderAcc.getBalance() - amount);
        plugin.getBankStorage().saveAccount(lenderAcc);

        plugin.getEconomy().depositPlayer(borrower, amount);

        int termDays = plugin.getConfig().getInt("credit.term-days", 10);
        double interestPercent = plugin.getConfig().getDouble("credit.total-interest-percent", 10.0);
        long now = System.currentTimeMillis();

        CreditInfo credit = new CreditInfo(
                bank.getName(),
                bank.getOwnerUuid(),
                bank.getOwnerName(),
                amount,
                now,
                termDays,
                interestPercent,
                0.0
        );
        profile.setActiveCredit(credit);
        plugin.getBankStorage().saveCreditProfile(profile);

        long dueMillis = now + (termDays * 86_400_000L);
        String dueDate = new SimpleDateFormat("dd.MM.yyyy HH:mm").format(new Date(dueMillis));

        plugin.getLangManager().send(borrower, "credit.taken-success", Map.of(
                "%bank%", bank.getName(),
                "%principal%", plugin.getLangManager().formatMoney(amount),
                "%due_date%", dueDate
        ));

        Player onlineLender = Bukkit.getPlayer(bank.getOwnerUuid());
        if (onlineLender != null && onlineLender.isOnline()) {
            plugin.getLangManager().send(onlineLender, "credit.lender-notify-issued", Map.of(
                    "%bank%", bank.getName(),
                    "%borrower%", borrower.getName(),
                    "%principal%", plugin.getLangManager().formatMoney(amount)
            ));
        }
    }
    public void repayCredit(Player borrower, Double requestedAmount) {
        CreditProfile profile = plugin.getBankStorage().getCreditProfile(borrower.getUniqueId());
        CreditInfo credit = profile.getActiveCredit();
        if (credit == null) {
            plugin.getLangManager().send(borrower, "credit.no-active-credit");
            return;
        }

        double remainingDue = getRemainingDue(credit);
        double cash = plugin.getEconomy().getBalance(borrower);
        if (cash <= 0.0001) {
            plugin.getLangManager().send(borrower, "account.not-enough-cash", Map.of(
                    "%cash%", plugin.getLangManager().formatMoney(cash)
            ));
            return;
        }

        double payAmount = (requestedAmount == null)
                ? Math.min(cash, remainingDue)
                : Math.min(requestedAmount, remainingDue);

        if (payAmount <= 0.0001) {
            plugin.getLangManager().send(borrower, "general.invalid-amount");
            return;
        }
        if (cash < payAmount) {
            plugin.getLangManager().send(borrower, "account.not-enough-cash", Map.of(
                    "%cash%", plugin.getLangManager().formatMoney(cash)
            ));
            return;
        }

        plugin.getEconomy().withdrawPlayer(borrower, payAmount);
        credit.addPaidAmount(payAmount);

        BankAccount lenderAcc = plugin.getBankStorage().getAccount(credit.getBankName(), credit.getLenderUuid());
        double maxBalance = plugin.getConfig().getDouble("account.max-balance", 10000000.0);
        lenderAcc.setBalance(Math.min(maxBalance, lenderAcc.getBalance() + payAmount));
        plugin.getBankStorage().saveAccount(lenderAcc);

        Player onlineLender = Bukkit.getPlayer(credit.getLenderUuid());
        if (onlineLender != null && onlineLender.isOnline()) {
            plugin.getLangManager().send(onlineLender, "credit.lender-notify-repaid", Map.of(
                    "%bank%", credit.getBankName(),
                    "%borrower%", borrower.getName(),
                    "%amount%", plugin.getLangManager().formatMoney(payAmount)
            ));
        }

        double newRemaining = getRemainingDue(credit);
        if (newRemaining <= 0.01) {
            double totalPaid = credit.getPaidAmount();
            if (!credit.isOverdue(System.currentTimeMillis())) {
                profile.incrementRepaidCreditsCount();
            }
            profile.setActiveCredit(null);
            plugin.getBankStorage().saveCreditProfile(profile);
            plugin.getCollectorManager().clearDebtorState(borrower.getUniqueId());

            plugin.getLangManager().send(borrower, "credit.repay-full", Map.of(
                    "%bank%", credit.getBankName(),
                    "%total_paid%", plugin.getLangManager().formatMoney(totalPaid)
            ));
        } else {
            plugin.getBankStorage().saveCreditProfile(profile);
            plugin.getLangManager().send(borrower, "credit.repay-partial", Map.of(
                    "%bank%", credit.getBankName(),
                    "%paid_now%", plugin.getLangManager().formatMoney(payAmount),
                    "%remaining%", plugin.getLangManager().formatMoney(newRemaining)
            ));
        }
    }
}
