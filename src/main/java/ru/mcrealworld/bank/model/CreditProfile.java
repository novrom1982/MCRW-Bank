package ru.mcrealworld.bank.model;

import java.util.UUID;

public class CreditProfile {
    private final UUID uuid;
    private int repaidCreditsCount;
    private CreditInfo activeCredit;

    public CreditProfile(UUID uuid) {
        this.uuid = uuid;
    }

    public UUID getUuid() { return uuid; }
    public int getRepaidCreditsCount() { return repaidCreditsCount; }
    public void setRepaidCreditsCount(int count) { this.repaidCreditsCount = Math.max(0, count); }
    public void incrementRepaidCreditsCount() { this.repaidCreditsCount++; }

    public CreditInfo getActiveCredit() { return activeCredit; }
    public void setActiveCredit(CreditInfo activeCredit) { this.activeCredit = activeCredit; }
    public boolean hasActiveCredit() { return activeCredit != null; }

    public boolean isEmpty() {
        return activeCredit == null && repaidCreditsCount == 0;
    }
}
