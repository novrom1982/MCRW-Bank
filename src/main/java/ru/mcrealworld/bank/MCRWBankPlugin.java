package ru.mcrealworld.bank;

import net.kyori.adventure.text.minimessage.MiniMessage;
import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;
import ru.mcrealworld.bank.command.BankCommand;
import ru.mcrealworld.bank.hook.BankPlaceholderExpansion;
import ru.mcrealworld.bank.hook.StatsHook;
import ru.mcrealworld.bank.listener.BankSignListener;
import ru.mcrealworld.bank.manager.CollectorManager;
import ru.mcrealworld.bank.manager.CreditManager;
import ru.mcrealworld.bank.model.BankAccount;
import ru.mcrealworld.bank.model.CityBank;
import ru.mcrealworld.bank.model.CreditInfo;
import ru.mcrealworld.bank.model.CreditProfile;
import ru.mcrealworld.bank.model.PendingAction;
import ru.mcrealworld.bank.storage.BankStorage;
import ru.mcrealworld.bank.task.InterestTask;
import ru.mcrealworld.bank.util.LangManager;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class MCRWBankPlugin extends JavaPlugin {
    private Economy economy;
    private LangManager langManager;
    private BankStorage bankStorage;
    private StatsHook statsHook;
    private CreditManager creditManager;
    private CollectorManager collectorManager;
    private InterestTask interestTask;
    private final Map<String, PendingAction> pendingActions = new ConcurrentHashMap<>();

    @Override
    public void onEnable() {
        saveDefaultConfig();
        if (!setupEconomy()) {
            getLogger().severe("Vault Economy provider not found! Disabling MCRW-Bank...");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        this.langManager = new LangManager(this);
        this.bankStorage = new BankStorage(this);
        this.statsHook = new StatsHook(this);
        this.creditManager = new CreditManager(this);
        this.collectorManager = new CollectorManager(this);

        BankCommand cmd = new BankCommand(this);
        PluginCommand bankCmd = getCommand("bank");
        if (bankCmd != null) {
            bankCmd.setExecutor(cmd);
            bankCmd.setTabCompleter(cmd);
        }

        getServer().getPluginManager().registerEvents(new BankSignListener(this), this);

        if (Bukkit.getPluginManager().getPlugin("PlaceholderAPI") != null) {
            new BankPlaceholderExpansion(this, "mcrwbank").register();
            new BankPlaceholderExpansion(this, "economybank").register();
        }

        startTasks();
        getLogger().info("MCRW-Bank v1.1.0 enabled successfully!");
    }

    @Override
    public void onDisable() {
        if (interestTask != null) interestTask.cancel();
        if (collectorManager != null) collectorManager.stop();
    }

    public void reloadPlugin() {
        reloadConfig();
        langManager.reload();
        bankStorage.clearCache();
        startTasks();
    }

    private void startTasks() {
        if (interestTask != null) interestTask.cancel();
        long intervalMinutes = Math.max(1L, getConfig().getLong("account.interest-interval-minutes", 60L));
        long ticks = intervalMinutes * 60L * 20L;
        interestTask = new InterestTask(this);
        interestTask.runTaskTimer(this, ticks, ticks);
        collectorManager.start();
    }

    private boolean setupEconomy() {
        if (getServer().getPluginManager().getPlugin("Vault") == null) return false;
        RegisteredServiceProvider<Economy> rsp = getServer().getServicesManager().getRegistration(Economy.class);
        if (rsp == null) return false;
        economy = rsp.getProvider();
        return economy != null;
    }

    public String createPendingAction(UUID playerUuid, PendingAction.ActionType type, String bankName,
                                      double amount, UUID lenderUuid, String lenderName, int timeoutSeconds) {
        String token = UUID.randomUUID().toString().substring(0, 8);
        long expires = System.currentTimeMillis() + (timeoutSeconds * 1000L);
        pendingActions.put(token, new PendingAction(token, playerUuid, type, bankName, amount, lenderUuid, lenderName, expires));
        return token;
    }

    public PendingAction consumePendingAction(UUID playerUuid, String token) {
        PendingAction action = pendingActions.remove(token);
        if (action == null || !action.getPlayerUuid().equals(playerUuid)) return null;
        return action;
    }

    public void depositToBank(Player player, CityBank bank, double amount) {
        double cash = economy.getBalance(player);
        if (cash < amount) {
            langManager.send(player, "account.not-enough-cash", Map.of("%cash%", langManager.formatMoney(cash)));
            return;
        }
        BankAccount acc = bankStorage.getAccount(bank.getName(), player.getUniqueId());
        double maxBalance = getConfig().getDouble("account.max-balance", 10000000.0);
        if (acc.getBalance() >= maxBalance) {
            langManager.send(player, "account.max-balance-reached", Map.of(
                    "%bank%", bank.getName(),
                    "%max_balance%", langManager.formatMoney(maxBalance)
            ));
            return;
        }
        double actualDeposit = Math.min(amount, maxBalance - acc.getBalance());
        economy.withdrawPlayer(player, actualDeposit);
        acc.setBalance(acc.getBalance() + actualDeposit);
        bankStorage.saveAccount(acc);

        langManager.send(player, "account.deposit-success", Map.of(
                "%bank%", bank.getName(),
                "%amount%", langManager.formatMoney(actualDeposit),
                "%balance%", langManager.formatMoney(acc.getBalance())
        ));
    }

    public void withdrawFromBank(Player player, CityBank bank, double amount) {
        BankAccount acc = bankStorage.getAccount(bank.getName(), player.getUniqueId());
        if (acc.getBalance() < amount) {
            langManager.send(player, "account.not-enough-bank", Map.of(
                    "%bank%", bank.getName(),
                    "%balance%", langManager.formatMoney(acc.getBalance())
            ));
            return;
        }
        acc.setBalance(acc.getBalance() - amount);
        bankStorage.saveAccount(acc);
        economy.depositPlayer(player, amount);

        langManager.send(player, "account.withdraw-success", Map.of(
                "%bank%", bank.getName(),
                "%amount%", langManager.formatMoney(amount),
                "%balance%", langManager.formatMoney(acc.getBalance())
        ));
    }

    public void sendSingleBankBalance(Player player, CityBank bank) {
        BankAccount acc = bankStorage.getAccount(bank.getName(), player.getUniqueId());
        double maxBalance = getConfig().getDouble("account.max-balance", 10000000.0);
        String statusLine = buildInterestStatusString(acc.getBalance());

        langManager.send(player, "account.balance", Map.of(
                "%bank%", bank.getName(),
                "%balance%", langManager.formatMoney(acc.getBalance()),
                "%max_balance%", langManager.formatMoney(maxBalance),
                "%cash%", langManager.formatMoney(economy.getBalance(player)),
                "%interest_status%", statusLine
        ));
        sendCreditStatusIfPresent(player);
    }

    public void sendAllBanksOverview(Player player) {
        langManager.send(player, "account.overview-header");
        boolean foundAny = false;
        for (CityBank bank : bankStorage.getAllBanks()) {
            BankAccount acc = bankStorage.getAccount(bank.getName(), player.getUniqueId());
            if (acc.getBalance() > 0.0001) {
                foundAny = true;
                langManager.send(player, "account.overview-entry", Map.of(
                        "%bank%", bank.getName(),
                        "%balance%", langManager.formatMoney(acc.getBalance()),
                        "%interest_status%", buildInterestStatusString(acc.getBalance())
                ));
            }
        }
        if (!foundAny) {
            langManager.send(player, "account.overview-empty", Map.of(
                    "%cash%", langManager.formatMoney(economy.getBalance(player))
            ));
        }
        sendCreditStatusIfPresent(player);
    }

    public void sendBankClientsPage(CommandSender sender, CityBank bank, int requestedPage) {
        List<BankAccount> clients = bankStorage.getBankClients(bank.getName());
        if (clients.isEmpty()) {
            langManager.send(sender, "banks.no-clients", Map.of("%bank%", bank.getName()));
            return;
        }

        int perPage = Math.max(1, getConfig().getInt("banks.clients-per-page", 10));
        int maxPage = Math.max(1, (int) Math.ceil(clients.size() / (double) perPage));
        int page = Math.min(Math.max(1, requestedPage), maxPage);

        double totalDeposits = 0.0;
        for (BankAccount acc : clients) {
            totalDeposits += acc.getBalance();
        }
        double ownerReserve = bankStorage.getAccount(bank.getName(), bank.getOwnerUuid()).getBalance();

        langManager.send(sender, "banks.clients-header", Map.of(
                "%bank%", bank.getName(),
                "%page%", String.valueOf(page),
                "%max_page%", String.valueOf(maxPage),
                "%count%", String.valueOf(clients.size()),
                "%total_deposits%", langManager.formatMoney(totalDeposits),
                "%owner_reserve%", langManager.formatMoney(ownerReserve)
        ));

        int start = (page - 1) * perPage;
        int end = Math.min(clients.size(), start + perPage);
        for (int i = start; i < end; i++) {
            BankAccount acc = clients.get(i);
            OfflinePlayer offline = Bukkit.getOfflinePlayer(acc.getUuid());
            String name = offline.getName() != null ? offline.getName() : acc.getUuid().toString().substring(0, 8);
            langManager.send(sender, "banks.clients-entry", Map.of(
                    "%index%", String.valueOf(i + 1),
                    "%player%", name,
                    "%balance%", langManager.formatMoney(acc.getBalance())
            ));
        }

        if (maxPage > 1) {
            String prevBtn = (page > 1)
                    ? MiniMessage.miniMessage().serialize(langManager.getComponent("banks.btn-prev", Map.of(
                    "%bank%", bank.getName(), "%prev_page%", String.valueOf(page - 1))))
                    : "";
            String nextBtn = (page < maxPage)
                    ? MiniMessage.miniMessage().serialize(langManager.getComponent("banks.btn-next", Map.of(
                    "%bank%", bank.getName(), "%next_page%", String.valueOf(page + 1))))
                    : "";
            langManager.send(sender, "banks.clients-footer", Map.of(
                    "%prev_btn%", prevBtn,
                    "%next_btn%", nextBtn
            ));
        }
    }

    private String buildInterestStatusString(double balance) {
        double threshold = getConfig().getDouble("account.interest-max-eligible-balance", 5000000.0);
        double pct = getConfig().getDouble("account.interest-percent", 0.5);
        String key = (balance <= threshold) ? "account.interest-active" : "account.interest-paused";
        return MiniMessage.miniMessage().serialize(langManager.getComponent(key, Map.of(
                "%percent%", String.valueOf(pct),
                "%threshold%", langManager.formatMoney(threshold)
        )));
    }

    private void sendCreditStatusIfPresent(Player player) {
        CreditProfile profile = bankStorage.getCreditProfile(player.getUniqueId());
        CreditInfo credit = profile.getActiveCredit();
        if (credit == null) return;

        long now = System.currentTimeMillis();
        int overdue = credit.getOverdueDays(now);
        String statusRaw = (overdue > 0)
                ? MiniMessage.miniMessage().serialize(
                langManager.getComponent("credit.status-overdue", Map.of("%overdue_days%", String.valueOf(overdue))))
                : MiniMessage.miniMessage().serialize(
                langManager.getComponent("credit.status-ok", null));

        langManager.send(player, "credit.status", Map.of(
                "%bank%", credit.getBankName(),
                "%principal%", langManager.formatMoney(credit.getPrincipal()),
                "%days_elapsed%", String.valueOf(credit.getElapsedDays(now)),
                "%term_days%", String.valueOf(credit.getTermDays()),
                "%overdue_status%", statusRaw,
                "%total_due%", langManager.formatMoney(creditManager.getRemainingDue(credit)),
                "%paid%", langManager.formatMoney(credit.getPaidAmount())
        ));
    }

    public void sendCreditLimitInfo(Player player) {
        double base = getConfig().getDouble("credit.base-limit", 10000.0);
        double statsBonus = statsHook.calculateStatsBonus(player.getUniqueId());
        CreditProfile profile = bankStorage.getCreditProfile(player.getUniqueId());
        double historyBonus = profile.getRepaidCreditsCount()
                * getConfig().getDouble("credit.bonus-per-repaid-credit", 5000.0);
        double total = creditManager.calculateCreditLimit(player.getUniqueId());

        langManager.send(player, "credit.limit-info", Map.of(
                "%limit%", langManager.formatMoney(total),
                "%base%", langManager.formatMoney(base),
                "%stats_bonus%", langManager.formatMoney(statsBonus),
                "%history_bonus%", langManager.formatMoney(historyBonus),
                "%days%", String.valueOf(getConfig().getInt("credit.term-days", 10)),
                "%percent%", String.valueOf((int) getConfig().getDouble("credit.total-interest-percent", 10.0))
        ));
    }

    public Economy getEconomy() { return economy; }
    public LangManager getLangManager() { return langManager; }
    public BankStorage getBankStorage() { return bankStorage; }
    public StatsHook getStatsHook() { return statsHook; }
    public CreditManager getCreditManager() { return creditManager; }
    public CollectorManager getCollectorManager() { return collectorManager; }
}
