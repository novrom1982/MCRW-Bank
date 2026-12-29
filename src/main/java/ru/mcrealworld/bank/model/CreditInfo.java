package ru.mcrealworld.bank.model;

import java.util.UUID;

public class CreditInfo {
    private final String bankName;
    private final UUID lenderUuid;
    private final String lenderName;
    private final double principal;
    private final long issuedAtMillis;
    private final int termDays;
    private final double totalInterestPercent;
    private double paidAmount;

    public CreditInfo(String bankName, UUID lenderUuid, String lenderName, double principal,
                      long issuedAtMillis, int termDays, double totalInterestPercent, double paidAmount) {
        this.bankName = bankName;
        this.lenderUuid = lenderUuid;
        this.lenderName = lenderName;
        this.principal = principal;
        this.issuedAtMillis = issuedAtMillis;
        this.termDays = termDays;
        this.totalInterestPercent = totalInterestPercent;
        this.paidAmount = paidAmount;
    }

    public String getBankName() { return bankName; }
    public UUID getLenderUuid() { return lenderUuid; }
    public String getLenderName() { return lenderName; }
    public double getPrincipal() { return principal; }
    public long getIssuedAtMillis() { return issuedAtMillis; }
    public int getTermDays() { return termDays; }
    public double getTotalInterestPercent() { return totalInterestPercent; }
    public double getPaidAmount() { return paidAmount; }
    public void addPaidAmount(double amount) { this.paidAmount += amount; }

    public int getElapsedDays(long nowMillis) {
        long diff = Math.max(0L, nowMillis - issuedAtMillis);
        return (int) (diff / 86_400_000L);
    }

    public int getOverdueDays(long nowMillis) {
        return Math.max(0, getElapsedDays(nowMillis) - termDays);
    }

    public boolean isOverdue(long nowMillis) {
        return getOverdueDays(nowMillis) > 0;
    }

    public double calculateTotalAccrued(long nowMillis, boolean minOneDay, double overdueDailyPenaltyPercent) {
        int elapsed = getElapsedDays(nowMillis);
        int billableDays = Math.min(elapsed, termDays);
        if (billableDays == 0 && minOneDay) {
            billableDays = 1;
        }
        double dailyRate = (totalInterestPercent / Math.max(1, termDays)) / 100.0;
        double baseInterest = principal * dailyRate * billableDays;
        double penalty = principal * (overdueDailyPenaltyPercent / 100.0) * getOverdueDays(nowMillis);
        return principal + baseInterest + penalty;
    }

    public double getRemainingDue(long nowMillis, boolean minOneDay, double overdueDailyPenaltyPercent) {
        double total = calculateTotalAccrued(nowMillis, minOneDay, overdueDailyPenaltyPercent);
        return Math.max(0.0, total - paidAmount);
    }
}
