package ru.mcrealworld.bank.hook;

import org.bukkit.Bukkit;
import ru.mcrealworld.bank.MCRWBankPlugin;

import java.lang.reflect.Method;
import java.util.UUID;

public class StatsHook {
    private final MCRWBankPlugin plugin;
    private Method getUniqueActiveDaysMethod;
    private Method getPlayTimeMethod;
    private boolean available;

    public StatsHook(MCRWBankPlugin plugin) {
        this.plugin = plugin;
        init();
    }

    private void init() {
        if (Bukkit.getPluginManager().getPlugin("MCRW-Stats") == null) {
            available = false;
            return;
        }
        try {
            Class<?> apiClass;
            try {
                apiClass = Class.forName("ru.mcrealworld.stats.service.MCRWStatsAPI");
            } catch (ClassNotFoundException e) {
                apiClass = Class.forName("ru.mcrealworld.stats.api.MCRWStatsAPI");
            }
            getUniqueActiveDaysMethod = apiClass.getMethod("getUniqueActiveDays", UUID.class);
            getPlayTimeMethod = apiClass.getMethod("getTotalPlayTimeSeconds", UUID.class);
            available = true;
            plugin.getLogger().info("Hooked into MCRW-Stats API for credit limit calculation.");
        } catch (Exception e) {
            available = false;
            plugin.getLogger().warning("Failed to hook MCRWStatsAPI: " + e.getMessage());
        }
    }

    public double calculateStatsBonus(UUID uuid) {
        if (!available || !plugin.getConfig().getBoolean("credit.stats-bonus.enabled", true)) {
            return 0.0;
        }
        double bonus = 0.0;
        try {
            int daysStep = plugin.getConfig().getInt("credit.stats-bonus.days-step", 30);
            double daysBonus = plugin.getConfig().getDouble("credit.stats-bonus.bonus-per-days-step", 10000.0);
            if (daysStep > 0 && daysBonus > 0) {
                int activeDays = ((Number) getUniqueActiveDaysMethod.invoke(null, uuid)).intValue();
                bonus += (activeDays / daysStep) * daysBonus;
            }

            int hoursStep = plugin.getConfig().getInt("credit.stats-bonus.hours-step", 10);
            double hoursBonus = plugin.getConfig().getDouble("credit.stats-bonus.bonus-per-hours-step", 1000.0);
            if (hoursStep > 0 && hoursBonus > 0) {
                long seconds = ((Number) getPlayTimeMethod.invoke(null, uuid)).longValue();
                long hours = seconds / 3600L;
                bonus += (hours / hoursStep) * hoursBonus;
            }
        } catch (Exception ignored) {
        }
        return bonus;
    }
}
