package ru.mcrealworld.bank.model;

import java.util.UUID;

public class PendingAction {
    public enum ActionType {
        CREDIT_TAKE,
        DEFAULT_RESET
    }

    private final String token;
    private final UUID playerUuid;
    private final ActionType type;
    private final String bankName;
    private final double amount;
    private final UUID lenderUuid;
    private final String lenderName;
    private final long expiresAtMillis;

    public PendingAction(String token, UUID playerUuid, ActionType type, String bankName,
                         double amount, UUID lenderUuid, String lenderName, long expiresAtMillis) {
        this.token = token;
        this.playerUuid = playerUuid;
        this.type = type;
        this.bankName = bankName;
        this.amount = amount;
        this.lenderUuid = lenderUuid;
        this.lenderName = lenderName;
        this.expiresAtMillis = expiresAtMillis;
    }

    public String getToken() { return token; }
    public UUID getPlayerUuid() { return playerUuid; }
    public ActionType getType() { return type; }
    public String getBankName() { return bankName; }
    public double getAmount() { return amount; }
    public UUID getLenderUuid() { return lenderUuid; }
    public String getLenderName() { return lenderName; }
    public boolean isExpired() { return System.currentTimeMillis() > expiresAtMillis; }
}
