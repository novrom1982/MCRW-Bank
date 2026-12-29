package ru.mcrealworld.bank.storage;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import ru.mcrealworld.bank.MCRWBankPlugin;
import ru.mcrealworld.bank.model.BankAccount;
import ru.mcrealworld.bank.model.CreditInfo;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class AccountStorage {
    private final MCRWBankPlugin plugin;
    private final File accountsDir;
    private final Map<UUID, BankAccount> cache = new ConcurrentHashMap<>();

    public AccountStorage(MCRWBankPlugin plugin) {
        this.plugin = plugin;
        this.accountsDir = new File(plugin.getDataFolder(), "Accounts");
        if (!accountsDir.exists()) {
            accountsDir.mkdirs();
        }
    }

    public BankAccount getAccount(UUID uuid) {
        return cache.computeIfAbsent(uuid, this::loadFromFile);
    }

    private BankAccount loadFromFile(UUID uuid) {
        BankAccount account = new BankAccount(uuid);
        File file = new File(accountsDir, uuid + ".yml");
        if (!file.exists()) {
            return account;
        }
        YamlConfiguration cfg = YamlConfiguration.loadConfiguration(file);
        account.setBalance(cfg.getDouble("Balance", 0.0));
        account.setRepaidCreditsCount(cfg.getInt("RepaidCredits", 0));

        ConfigurationSection cs = cfg.getConfigurationSection("Credit");
        if (cs != null && cs.contains("Principal")) {
            try {
                UUID lenderUuid = UUID.fromString(cs.getString("LenderUuid", ""));
                String lenderName = cs.getString("LenderName", "Unknown");
                double principal = cs.getDouble("Principal", 0.0);
                long issuedAt = cs.getLong("IssuedAt", System.currentTimeMillis());
                int termDays = cs.getInt("TermDays", 10);
                double interestPct = cs.getDouble("TotalInterestPercent", 10.0);
                double paid = cs.getDouble("PaidAmount", 0.0);
                if (principal > 0) {
                    account.setActiveCredit(new CreditInfo(
                            lenderUuid, lenderName, principal, issuedAt, termDays, interestPct, paid
                    ));
                }
            } catch (IllegalArgumentException ignored) {
            }
        }
        return account;
    }

    public void saveAccount(BankAccount account) {
        File file = new File(accountsDir, account.getUuid() + ".yml");
        boolean deleteEmpty = plugin.getConfig().getBoolean("account.delete-empty-account-files", true);

        if (account.isEmpty() && deleteEmpty) {
            if (file.exists()) {
                file.delete();
            }
            return;
        }

        if (account.isEmpty() && !file.exists()) {
            return;
        }

        YamlConfiguration cfg = new YamlConfiguration();
        cfg.set("Balance", account.getBalance());
        if (account.getRepaidCreditsCount() > 0) {
            cfg.set("RepaidCredits", account.getRepaidCreditsCount());
        }

        CreditInfo credit = account.getActiveCredit();
        if (credit != null) {
            cfg.set("Credit.LenderUuid", credit.getLenderUuid().toString());
            cfg.set("Credit.LenderName", credit.getLenderName());
            cfg.set("Credit.Principal", credit.getPrincipal());
            cfg.set("Credit.IssuedAt", credit.getIssuedAtMillis());
            cfg.set("Credit.TermDays", credit.getTermDays());
            cfg.set("Credit.TotalInterestPercent", credit.getTotalInterestPercent());
            cfg.set("Credit.PaidAmount", credit.getPaidAmount());
        }

        try {
            cfg.save(file);
        } catch (IOException e) {
            plugin.getLogger().severe("Failed to save account " + account.getUuid() + ": " + e.getMessage());
        }
    }
    public List<BankAccount> getAllDebtors() {
        List<BankAccount> debtors = new ArrayList<>();
        File[] files = accountsDir.listFiles((dir, name) -> name.endsWith(".yml"));
        if (files == null) return debtors;

        for (File file : files) {
            String raw = file.getName().substring(0, file.getName().length() - 4);
            try {
                UUID uuid = UUID.fromString(raw);
                BankAccount acc = getAccount(uuid);
                if (acc.hasActiveCredit()) {
                    debtors.add(acc);
                }
            } catch (IllegalArgumentException ignored) {
            }
        }
        return debtors;
    }

    public int[] importFromOldFolder() {
        int imported = 0;
        int skippedEmpty = 0;
        int existing = 0;

        File oldDir = new File(plugin.getDataFolder(), "AccountsOld");
        if (!oldDir.exists() || !oldDir.isDirectory()) {
            return new int[]{0, 0, 0};
        }

        File[] files = oldDir.listFiles((dir, name) -> name.endsWith(".yml"));
        if (files == null) {
            return new int[]{0, 0, 0};
        }

        for (File oldFile : files) {
            String raw = oldFile.getName().substring(0, oldFile.getName().length() - 4);
            UUID uuid;
            try {
                uuid = UUID.fromString(raw);
            } catch (IllegalArgumentException e) {
                continue;
            }

            YamlConfiguration oldCfg = YamlConfiguration.loadConfiguration(oldFile);
            double balance = oldCfg.getDouble("Balance", 0.0);
            if (balance <= 0.0001) {
                skippedEmpty++;
                continue;
            }

            File targetFile = new File(accountsDir, uuid + ".yml");
            if (targetFile.exists()) {
                existing++;
                continue;
            }

            BankAccount account = new BankAccount(uuid);
            account.setBalance(balance);
            cache.put(uuid, account);
            saveAccount(account);
            imported++;
        }
        return new int[]{imported, skippedEmpty, existing};
    }

    public void clearCache() {
        cache.clear();
    }
}
