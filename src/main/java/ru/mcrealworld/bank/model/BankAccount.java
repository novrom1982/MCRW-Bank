package ru.mcrealworld.bank.model;

import java.util.UUID;

public class BankAccount {
    private final String bankName;
    private final UUID uuid;
    private double balance;

    public BankAccount(String bankName, UUID uuid) {
        this.bankName = bankName;
        this.uuid = uuid;
    }

    public String getBankName() { return bankName; }
    public UUID getUuid() { return uuid; }
    public double getBalance() { return balance; }
    public void setBalance(double balance) { this.balance = Math.max(0.0, balance); }

    public boolean isEmpty() {
        return balance <= 0.0001;
    }
}
