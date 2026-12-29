package ru.mcrealworld.bank;

import net.kyori.adventure.text.minimessage.MiniMessage;
import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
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
import ru.mcrealworld.bank.model.CreditInfo;
import ru.mcrealworld.bank.model.PendingAction;
import ru.mcrealworld.bank.storage.AccountStorage;
import ru.mcrealworld.bank.task.InterestTask;
import ru.mcrealworld.bank.util.LangManager;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class MCRWBankPlugin extends JavaPlugin {
    private Economy economy;
    private LangManager langManager;
    private AccountStorage accountStorage;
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
        this.accountStorage = new AccountStorage(this);
        this.statsHook = new StatsHook(this);
        this.creditManager = new CreditManager(this);
        this.collectorManager = new CollectorManager(this);

        int[] importStats = accountStorage.importFromOldFolder();
        if (importStats[0] > 0 || importStats[1] > 0) {
            getLogger().info("AccountsOld migration: imported=" + importStats[0]
                    + ", skippedEmpty=" + importStats[1] + ", existing=" + importStats[2]);
        }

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
        getLogger().info("MCRW-Bank enabled successfully!");
    }

    @Override
    public void onDisable() {
        if (interestTask != null) interestTask.cancel();
        if (collectorManager != null) collectorManager.stop();
    }

    public void reloadPlugin() {
        reloadConfig();
        langManager.reload();
        accountStorage.clearCache();
        accountStorage.importFromOldFolder();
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
    public String createPendingAction(UUID playerUuid, PendingAction.ActionType type, double amount,
                                      UUID lenderUuid, String lenderName, int timeoutSeconds) {
        String token = UUID.randomUUID().toString().substring(0, 8);
        long expires = System.currentTimeMillis() + (timeoutSeconds * 1000L);
        pendingActions.put(token, new PendingAction(token, playerUuid, type, amount, lenderUuid, lenderName, expires));
        return token;
    }

    public PendingAction consumePendingAction(UUID playerUuid, String token) {
        PendingAction action = pendingActions.remove(token);
        if (action == null || !action.getPlayerUuid().equals(playerUuid)) return null;
        return action;
    }

    public void depositToBank(Player player, double amount) {
        double cash = economy.getBalance(player);
        if (cash < amount) {
            langManager.send(player, "account.not-enough-cash", Map.of("%cash%", langManager.formatMoney(cash)));
            return;
        }
        BankAccount acc = accountStorage.getAccount(player.getUniqueId());
        double maxBalance = getConfig().getDouble("account.max-balance", 10000000.0);
        if (acc.getBalance() >= maxBalance) {
            langManager.send(player, "account.max-balance-reached", Map.of("%max_balance%", langManager.formatMoney(maxBalance)));
            return;
        }
        double actualDeposit = Math.min(amount, maxBalance - acc.getBalance());
        economy.withdrawPlayer(player, actualDeposit);
        acc.setBalance(acc.getBalance() + actualDeposit);
        accountStorage.saveAccount(acc);

        langManager.send(player, "account.deposit-success", Map.of(
                "%amount%", langManager.formatMoney(actualDeposit),
                "%balance%", langManager.formatMoney(acc.getBalance())
        ));
    }

    public void withdrawFromBank(Player player, double amount) {
        BankAccount acc = accountStorage.getAccount(player.getUniqueId());
        if (acc.getBalance() < amount) {
            langManager.send(player, "account.not-enough-bank", Map.of("%balance%", langManager.formatMoney(acc.getBalance())));
            return;
        }
        acc.setBalance(acc.getBalance() - amount);
        accountStorage.saveAccount(acc);
        economy.depositPlayer(player, amount);

        langManager.send(player, "account.withdraw-success", Map.of(
                "%amount%", langManager.formatMoney(amount),
                "%balance%", langManager.formatMoney(acc.getBalance())
        ));
    }

    public void sendBalanceOverview(Player player) {
        BankAccount acc = accountStorage.getAccount(player.getUniqueId());
        double maxBalance = getConfig().getDouble("account.max-balance", 10000000.0);
        double threshold = getConfig().getDouble("account.interest-max-eligible-balance", 5000000.0);
        double pct = getConfig().getDouble("account.interest-percent", 0.5);

        String rawStatusKey = (acc.getBalance() <= threshold) ? "account.interest-active" : "account.interest-paused";
        String statusLine = MiniMessage.miniMessage().serialize(langManager.getComponent(rawStatusKey, Map.of(
                "%percent%", String.valueOf(pct),
                "%threshold%", langManager.formatMoney(threshold)
        )));

        langManager.send(player, "account.balance", Map.of(
                "%balance%", langManager.formatMoney(acc.getBalance()),
                "%max_balance%", langManager.formatMoney(maxBalance),
                "%cash%", langManager.formatMoney(economy.getBalance(player)),
                "%interest_status%", statusLine
        ));

        CreditInfo credit = acc.getActiveCredit();
        if (credit != null) {
            long now = System.currentTimeMillis();
            int overdue = credit.getOverdueDays(now);
            String statusRaw = (overdue > 0)
                    ? MiniMessage.miniMessage().serialize(
                            langManager.getComponent("credit.status-overdue", Map.of("%overdue_days%", String.valueOf(overdue))))
                    : MiniMessage.miniMessage().serialize(
                            langManager.getComponent("credit.status-ok", null));

            langManager.send(player, "credit.status", Map.of(
                    "%lender%", credit.getLenderName(),
                    "%principal%", langManager.formatMoney(credit.getPrincipal()),
                    "%days_elapsed%", String.valueOf(credit.getElapsedDays(now)),
                    "%term_days%", String.valueOf(credit.getTermDays()),
                    "%overdue_status%", statusRaw,
                    "%total_due%", langManager.formatMoney(creditManager.getRemainingDue(credit)),
                    "%paid%", langManager.formatMoney(credit.getPaidAmount())
            ));
        }
    }

    public void sendCreditLimitInfo(Player player) {
        double base = getConfig().getDouble("credit.base-limit", 10000.0);
        double statsBonus = statsHook.calculateStatsBonus(player.getUniqueId());
        BankAccount acc = accountStorage.getAccount(player.getUniqueId());
        double historyBonus = acc.getRepaidCreditsCount()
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
    public AccountStorage getAccountStorage() { return accountStorage; }
    public StatsHook getStatsHook() { return statsHook; }
    public CreditManager getCreditManager() { return creditManager; }
    public CollectorManager getCollectorManager() { return collectorManager; }
}
