package ru.mcrealworld.bank.model;

import java.util.Locale;

public enum SignType {
    BALANCE("balance", false),
    DEPOSIT("deposit", true),
    WITHDRAW("withdraw", true),
    INFO("info", false),
    CREDIT("credit", false),
    CLIMIT("climit", false),
    CREDITINFO("creditinfo", false),
    DEFAULT("default", false);

    private final String key;
    private final boolean requiresAmount;

    SignType(String key, boolean requiresAmount) {
        this.key = key;
        this.requiresAmount = requiresAmount;
    }

    public String getKey() {
        return key;
    }

    public boolean requiresAmount() {
        return requiresAmount;
    }

    public static SignType fromInput(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String clean = raw.trim().toLowerCase(Locale.ROOT);
        return switch (clean) {
            case "balance", "баланс" -> BALANCE;
            case "deposit", "внести" -> DEPOSIT;
            case "withdraw", "снять" -> WITHDRAW;
            case "info", "инфо", "информация" -> INFO;
            case "credit", "кредит" -> CREDIT;
            case "climit", "лимит", "кредитный лимит" -> CLIMIT;
            case "creditinfo", "кредитинфо" -> CREDITINFO;
            case "default", "дефолт" -> DEFAULT;
            default -> null;
        };
    }
}
