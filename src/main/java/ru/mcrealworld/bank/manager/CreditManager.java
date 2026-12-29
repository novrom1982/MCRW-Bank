package ru.mcrealworld.bank.manager;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import ru.mcrealworld.bank.MCRWBankPlugin;
import ru.mcrealworld.bank.model.BankAccount;
import ru.mcrealworld.bank.model.CreditInfo;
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
        BankAccount account = plugin.getAccountStorage().getAccount(uuid);
        double historyBonus = account.getRepaidCreditsCount()
                * plugin.getConfig().getDouble("credit.bonus-per-repaid-credit", 5000.0);
        return Math.min(max, base + statsBonus + historyBonus);
    }

    public double getRemainingDue(CreditInfo credit) {
        boolean minOneDay = plugin.getConfig().getBoolean("credit.min-one-day-interest", true);
        double penalty = plugin.getConfig().getDouble("credit.overdue-daily-penalty-percent", 2.0);
        return credit.getRemainingDue(System.currentTimeMillis(), minOneDay, penalty);
    }

    public void executeConfirmedCredit(Player borrower, PendingAction action) {
        BankAccount borrowerAcc = plugin.getAccountStorage().getAccount(borrower.getUniqueId());
        if (borrowerAcc.hasActiveCredit()) {
            double due = getRemainingDue(borrowerAcc.getActiveCredit());
            plugin.getLangManager().send(borrower, "credit.already-active", Map.of(
                    "%total_due%", plugin.getLangManager().formatMoney(due)
            ));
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

        BankAccount lenderAcc = plugin.getAccountStorage().getAccount(action.getLenderUuid());
        if (lenderAcc.getBalance() < amount) {
            plugin.getLangManager().send(borrower, "credit.lender-no-funds", Map.of(
                    "%lender%", action.getLenderName(),
                    "%amount%", plugin.getLangManager().formatMoney(amount)
            ));
            return;
        }

        lenderAcc.setBalance(lenderAcc.getBalance() - amount);
        plugin.getAccountStorage().saveAccount(lenderAcc);

        plugin.getEconomy().depositPlayer(borrower, amount);

        int termDays = plugin.getConfig().getInt("credit.term-days", 10);
        double interestPercent = plugin.getConfig().getDouble("credit.total-interest-percent", 10.0);
        long now = System.currentTimeMillis();

        CreditInfo credit = new CreditInfo(
                action.getLenderUuid(),
                action.getLenderName(),
                amount,
                now,
                termDays,
                interestPercent,
                0.0
        );
        borrowerAcc.setActiveCredit(credit);
        plugin.getAccountStorage().saveAccount(borrowerAcc);

        long dueMillis = now + (termDays * 86_400_000L);
        String dueDate = new SimpleDateFormat("dd.MM.yyyy HH:mm").format(new Date(dueMillis));

        plugin.getLangManager().send(borrower, "credit.taken-success", Map.of(
                "%principal%", plugin.getLangManager().formatMoney(amount),
                "%due_date%", dueDate
        ));

        Player onlineLender = Bukkit.getPlayer(action.getLenderUuid());
        if (onlineLender != null && onlineLender.isOnline()) {
            plugin.getLangManager().send(onlineLender, "credit.lender-notify-issued", Map.of(
                    "%borrower%", borrower.getName(),
                    "%principal%", plugin.getLangManager().formatMoney(amount)
            ));
        }
    }

    public void repayCredit(Player borrower, Double requestedAmount) {
        BankAccount borrowerAcc = plugin.getAccountStorage().getAccount(borrower.getUniqueId());
        CreditInfo credit = borrowerAcc.getActiveCredit();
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

        BankAccount lenderAcc = plugin.getAccountStorage().getAccount(credit.getLenderUuid());
        double maxBalance = plugin.getConfig().getDouble("account.max-balance", 10000000.0);
        lenderAcc.setBalance(Math.min(maxBalance, lenderAcc.getBalance() + payAmount));
        plugin.getAccountStorage().saveAccount(lenderAcc);

        Player onlineLender = Bukkit.getPlayer(credit.getLenderUuid());
        if (onlineLender != null && onlineLender.isOnline()) {
            plugin.getLangManager().send(onlineLender, "credit.lender-notify-repaid", Map.of(
                    "%borrower%", borrower.getName(),
                    "%amount%", plugin.getLangManager().formatMoney(payAmount)
            ));
        }

        double newRemaining = getRemainingDue(credit);
        if (newRemaining <= 0.01) {
            double totalPaid = credit.getPaidAmount();
            if (!credit.isOverdue(System.currentTimeMillis())) {
                borrowerAcc.incrementRepaidCreditsCount();
            }
            borrowerAcc.setActiveCredit(null);
            plugin.getAccountStorage().saveAccount(borrowerAcc);
            plugin.getCollectorManager().clearDebtorState(borrower.getUniqueId());

            plugin.getLangManager().send(borrower, "credit.repay-full", Map.of(
                    "%total_paid%", plugin.getLangManager().formatMoney(totalPaid)
            ));
        } else {
            plugin.getAccountStorage().saveAccount(borrowerAcc);
            plugin.getLangManager().send(borrower, "credit.repay-partial", Map.of(
                    "%paid_now%", plugin.getLangManager().formatMoney(payAmount),
                    "%remaining%", plugin.getLangManager().formatMoney(newRemaining)
            ));
        }
    }
}

