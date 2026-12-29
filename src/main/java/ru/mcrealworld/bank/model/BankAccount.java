package ru.mcrealworld.bank.model;

import java.util.UUID;

public class BankAccount {
    private final UUID uuid;
    private double balance;
    private int repaidCreditsCount;
    private CreditInfo activeCredit;

    public BankAccount(UUID uuid) {
        this.uuid = uuid;
    }

    public UUID getUuid() { return uuid; }
    public double getBalance() { return balance; }
    public void setBalance(double balance) { this.balance = Math.max(0.0, balance); }

    public int getRepaidCreditsCount() { return repaidCreditsCount; }
    public void setRepaidCreditsCount(int repaidCreditsCount) { this.repaidCreditsCount = Math.max(0, repaidCreditsCount); }
    public void incrementRepaidCreditsCount() { this.repaidCreditsCount++; }

    public CreditInfo getActiveCredit() { return activeCredit; }
    public void setActiveCredit(CreditInfo activeCredit) { this.activeCredit = activeCredit; }
    public boolean hasActiveCredit() { return activeCredit != null; }

    public boolean isEmpty() {
        return balance <= 0.0001 && activeCredit == null && repaidCreditsCount == 0;
    }
}
