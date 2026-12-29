package ru.mcrealworld.bank.storage;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import ru.mcrealworld.bank.MCRWBankPlugin;
import ru.mcrealworld.bank.model.BankAccount;
import ru.mcrealworld.bank.model.CityBank;
import ru.mcrealworld.bank.model.CreditInfo;
import ru.mcrealworld.bank.model.CreditProfile;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class BankStorage {
    private final MCRWBankPlugin plugin;
    private final File banksDir;
    private final File bureauDir;

    private final Map<String, CityBank> banksByKey = new ConcurrentHashMap<>();
    private final Map<UUID, CityBank> banksByOwner = new ConcurrentHashMap<>();
    private final Map<String, BankAccount> accountCache = new ConcurrentHashMap<>();
    private final Map<UUID, CreditProfile> creditCache = new ConcurrentHashMap<>();

    public BankStorage(MCRWBankPlugin plugin) {
        this.plugin = plugin;
        this.banksDir = new File(plugin.getDataFolder(), "Banks");
        this.bureauDir = new File(plugin.getDataFolder(), "CreditBureau");
        if (!banksDir.exists()) banksDir.mkdirs();
        if (!bureauDir.exists()) bureauDir.mkdirs();
        loadAllBanks();
    }

    public void loadAllBanks() {
        banksByKey.clear();
        banksByOwner.clear();
        File[] folders = banksDir.listFiles(File::isDirectory);
        if (folders == null) return;

        for (File folder : folders) {
            File meta = new File(folder, "bank.yml");
            if (!meta.exists()) continue;
            YamlConfiguration cfg = YamlConfiguration.loadConfiguration(meta);
            String name = cfg.getString("Name", folder.getName());
            String ownerUuidStr = cfg.getString("OwnerUuid", "");
            String ownerName = cfg.getString("OwnerName", "Unknown");
            long createdAt = cfg.getLong("CreatedAt", System.currentTimeMillis());
            try {
                UUID ownerUuid = UUID.fromString(ownerUuidStr);
                CityBank bank = new CityBank(name, ownerUuid, ownerName, createdAt);
                banksByKey.put(name.toLowerCase(Locale.ROOT), bank);
                banksByOwner.put(ownerUuid, bank);
            } catch (IllegalArgumentException ignored) {
            }
        }
    }

    public CityBank getBank(String name) {
        if (name == null) return null;
        return banksByKey.get(name.toLowerCase(Locale.ROOT));
    }

    public CityBank getBankByOwner(UUID ownerUuid) {
        return banksByOwner.get(ownerUuid);
    }

    public List<CityBank> getAllBanks() {
        return new ArrayList<>(banksByKey.values());
    }
    public CityBank createBank(String name, UUID ownerUuid, String ownerName) {
        File bankFolder = new File(banksDir, name);
        File accountsFolder = new File(bankFolder, "Accounts");
        accountsFolder.mkdirs();

        long now = System.currentTimeMillis();
        CityBank bank = new CityBank(name, ownerUuid, ownerName, now);
        YamlConfiguration cfg = new YamlConfiguration();
        cfg.set("Name", name);
        cfg.set("OwnerUuid", ownerUuid.toString());
        cfg.set("OwnerName", ownerName);
        cfg.set("CreatedAt", now);
        try {
            cfg.save(new File(bankFolder, "bank.yml"));
        } catch (IOException e) {
            plugin.getLogger().severe("Failed to save bank.yml for " + name + ": " + e.getMessage());
        }

        banksByKey.put(name.toLowerCase(Locale.ROOT), bank);
        banksByOwner.put(ownerUuid, bank);
        return bank;
    }

    public BankAccount getAccount(String bankName, UUID playerUuid) {
        CityBank bank = getBank(bankName);
        String canonical = (bank != null) ? bank.getName() : bankName;
        String cacheKey = canonical.toLowerCase(Locale.ROOT) + ":" + playerUuid;
        return accountCache.computeIfAbsent(cacheKey, k -> loadAccountFromFile(canonical, playerUuid));
    }

    private BankAccount loadAccountFromFile(String bankName, UUID playerUuid) {
        BankAccount account = new BankAccount(bankName, playerUuid);
        File file = new File(new File(new File(banksDir, bankName), "Accounts"), playerUuid + ".yml");
        if (!file.exists()) return account;

        YamlConfiguration cfg = YamlConfiguration.loadConfiguration(file);
        account.setBalance(cfg.getDouble("Balance", 0.0));
        return account;
    }

    public void saveAccount(BankAccount account) {
        File accountsDir = new File(new File(banksDir, account.getBankName()), "Accounts");
        if (!accountsDir.exists()) accountsDir.mkdirs();

        File file = new File(accountsDir, account.getUuid() + ".yml");
        boolean deleteEmpty = plugin.getConfig().getBoolean("account.delete-empty-account-files", true);

        if (account.isEmpty() && deleteEmpty) {
            if (file.exists()) file.delete();
            return;
        }
        if (account.isEmpty() && !file.exists()) return;

        YamlConfiguration cfg = new YamlConfiguration();
        cfg.set("Balance", account.getBalance());
        try {
            cfg.save(file);
        } catch (IOException e) {
            plugin.getLogger().severe("Failed to save account " + account.getUuid() + " in " + account.getBankName());
        }
    }

    public List<BankAccount> getBankClients(String bankName) {
        List<BankAccount> clients = new ArrayList<>();
        CityBank bank = getBank(bankName);
        if (bank == null) return clients;

        File accountsDir = new File(new File(banksDir, bank.getName()), "Accounts");
        File[] files = accountsDir.listFiles((dir, name) -> name.endsWith(".yml"));
        if (files == null) return clients;

        for (File file : files) {
            String raw = file.getName().substring(0, file.getName().length() - 4);
            try {
                UUID uuid = UUID.fromString(raw);
                BankAccount acc = getAccount(bank.getName(), uuid);
                if (acc.getBalance() > 0.0001) {
                    clients.add(acc);
                }
            } catch (IllegalArgumentException ignored) {
            }
        }
        clients.sort(Comparator.comparingDouble(BankAccount::getBalance).reversed());
        return clients;
    }
    public CreditProfile getCreditProfile(UUID uuid) {
        return creditCache.computeIfAbsent(uuid, this::loadCreditProfile);
    }

    private CreditProfile loadCreditProfile(UUID uuid) {
        CreditProfile profile = new CreditProfile(uuid);
        File file = new File(bureauDir, uuid + ".yml");
        if (!file.exists()) return profile;

        YamlConfiguration cfg = YamlConfiguration.loadConfiguration(file);
        profile.setRepaidCreditsCount(cfg.getInt("RepaidCredits", 0));

        ConfigurationSection cs = cfg.getConfigurationSection("Credit");
        if (cs != null && cs.contains("Principal")) {
            try {
                String bankName = cs.getString("BankName", "CentralBank");
                UUID lenderUuid = UUID.fromString(cs.getString("LenderUuid", ""));
                String lenderName = cs.getString("LenderName", "Unknown");
                double principal = cs.getDouble("Principal", 0.0);
                long issuedAt = cs.getLong("IssuedAt", System.currentTimeMillis());
                int termDays = cs.getInt("TermDays", 10);
                double interestPct = cs.getDouble("TotalInterestPercent", 10.0);
                double paid = cs.getDouble("PaidAmount", 0.0);
                if (principal > 0) {
                    profile.setActiveCredit(new CreditInfo(
                            bankName, lenderUuid, lenderName, principal, issuedAt, termDays, interestPct, paid
                    ));
                }
            } catch (IllegalArgumentException ignored) {
            }
        }
        return profile;
    }

    public void saveCreditProfile(CreditProfile profile) {
        File file = new File(bureauDir, profile.getUuid() + ".yml");
        if (profile.isEmpty()) {
            if (file.exists()) file.delete();
            return;
        }

        YamlConfiguration cfg = new YamlConfiguration();
        if (profile.getRepaidCreditsCount() > 0) {
            cfg.set("RepaidCredits", profile.getRepaidCreditsCount());
        }
        CreditInfo credit = profile.getActiveCredit();
        if (credit != null) {
            cfg.set("Credit.BankName", credit.getBankName());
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
            plugin.getLogger().severe("Failed to save credit profile for " + profile.getUuid());
        }
    }

    public int[] migrateLegacyAccountsToBank(String targetBankName) {
        int imported = 0;
        int skippedEmpty = 0;
        int existing = 0;

        CityBank bank = getBank(targetBankName);
        if (bank == null) return new int[]{0, 0, 0};

        File legacyDir = new File(plugin.getDataFolder(), "Accounts");
        if (!legacyDir.exists() || !legacyDir.isDirectory()) {
            return new int[]{0, 0, 0};
        }

        File[] files = legacyDir.listFiles((dir, name) -> name.endsWith(".yml"));
        if (files == null) return new int[]{0, 0, 0};

        for (File legacyFile : files) {
            String raw = legacyFile.getName().substring(0, legacyFile.getName().length() - 4);
            UUID uuid;
            try {
                uuid = UUID.fromString(raw);
            } catch (IllegalArgumentException e) {
                continue;
            }

            YamlConfiguration oldCfg = YamlConfiguration.loadConfiguration(legacyFile);
            double balance = oldCfg.getDouble("Balance", 0.0);
            if (balance <= 0.0001) {
                skippedEmpty++;
                continue;
            }

            File targetFile = new File(new File(new File(banksDir, bank.getName()), "Accounts"), uuid + ".yml");
            if (targetFile.exists()) {
                existing++;
                continue;
            }

            BankAccount account = new BankAccount(bank.getName(), uuid);
            account.setBalance(balance);
            accountCache.put(bank.getName().toLowerCase(Locale.ROOT) + ":" + uuid, account);
            saveAccount(account);
            imported++;
        }
        return new int[]{imported, skippedEmpty, existing};
    }

    public void clearCache() {
        accountCache.clear();
        creditCache.clear();
        loadAllBanks();
    }
}
