package ru.mcrealworld.bank.manager;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitRunnable;
import ru.mcrealworld.bank.MCRWBankPlugin;
import ru.mcrealworld.bank.model.BankAccount;
import ru.mcrealworld.bank.model.CreditInfo;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class CollectorManager {
    private static class DebtorWaveState {
        long warnedAtMillis;
        long lastWaveAtMillis;
    }

    private final MCRWBankPlugin plugin;
    private final Map<UUID, DebtorWaveState> states = new ConcurrentHashMap<>();
    private BukkitRunnable ticker;

    public CollectorManager(MCRWBankPlugin plugin) {
        this.plugin = plugin;
    }

    public void start() {
        stop();
        if (!plugin.getConfig().getBoolean("collectors.enabled", true)) {
            return;
        }
        ticker = new BukkitRunnable() {
            @Override
            public void run() {
                tickAllOnlineDebtors();
            }
        };
        ticker.runTaskTimer(plugin, 200L, 600L);
    }

    public void stop() {
        if (ticker != null) {
            ticker.cancel();
            ticker = null;
        }
    }

    public void clearDebtorState(UUID uuid) {
        states.remove(uuid);
    }

    private void tickAllOnlineDebtors() {
        long now = System.currentTimeMillis();
        long graceMillis = plugin.getConfig().getLong("collectors.warning-grace-minutes", 10L) * 60_000L;
        long waveIntervalMillis = plugin.getConfig().getLong("collectors.wave-interval-minutes", 60L) * 60_000L;
        List<String> disabledWorlds = plugin.getConfig().getStringList("collectors.disabled-worlds");

        for (Player player : Bukkit.getOnlinePlayers()) {
            if (disabledWorlds.contains(player.getWorld().getName())) {
                continue;
            }
            BankAccount account = plugin.getAccountStorage().getAccount(player.getUniqueId());
            CreditInfo credit = account.getActiveCredit();
            if (credit == null || !credit.isOverdue(now)) {
                states.remove(player.getUniqueId());
                continue;
            }

            int overdueDays = credit.getOverdueDays(now);
            if (tryArrestIfEligible(player, overdueDays)) {
                continue;
            }

            DebtorWaveState state = states.computeIfAbsent(player.getUniqueId(), k -> new DebtorWaveState());
            if (state.warnedAtMillis == 0L) {
                state.warnedAtMillis = now;
                sendWarning(player, credit, overdueDays);
                continue;
            }

            if (state.lastWaveAtMillis == 0L) {
                if (now - state.warnedAtMillis >= graceMillis) {
                    state.lastWaveAtMillis = now;
                    spawnWaveFor(player, overdueDays);
                }
            } else if (now - state.lastWaveAtMillis >= waveIntervalMillis) {
                state.lastWaveAtMillis = now;
                spawnWaveFor(player, overdueDays);
            }
        }
    }
    private void sendWarning(Player player, CreditInfo credit, int overdueDays) {
        double due = plugin.getCreditManager().getRemainingDue(credit);
        String waveName = resolveWaveName(overdueDays);
        long graceMinutes = plugin.getConfig().getLong("collectors.warning-grace-minutes", 10L);

        plugin.getLangManager().send(player, "collectors.warning", Map.of(
                "%overdue_days%", String.valueOf(overdueDays),
                "%total_due%", plugin.getLangManager().formatMoney(due),
                "%minutes%", String.valueOf(graceMinutes),
                "%wave_name%", waveName
        ));
    }

    public void spawnWaveFor(Player player, int overdueDays) {
        ConfigurationSection section = resolveWaveSection(overdueDays);
        if (section == null) return;

        String waveName = section.getString("name", "Отряд коллекторов");
        List<String> commands = section.getStringList("commands");
        Location loc = player.getLocation();

        for (String rawCmd : commands) {
            String cmd = rawCmd
                    .replace("%player%", player.getName())
                    .replace("%world%", loc.getWorld().getName())
                    .replace("%x%", String.format("%.1f", loc.getX()))
                    .replace("%y%", String.format("%.1f", loc.getY()))
                    .replace("%z%", String.format("%.1f", loc.getZ()));
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), cmd);
        }

        plugin.getLangManager().send(player, "collectors.wave-spawned", Map.of(
                "%wave_name%", waveName,
                "%player%", player.getName()
        ));
    }

    private boolean tryArrestIfEligible(Player player, int overdueDays) {
        if (!plugin.getConfig().getBoolean("collectors.arrest.enabled", false)) {
            return false;
        }
        int arrestDay = plugin.getConfig().getInt("collectors.arrest.overdue-day", 7);
        if (overdueDays < arrestDay) {
            return false;
        }
        String cmd = plugin.getConfig().getString("collectors.arrest.command", "")
                .replace("%player%", player.getName());
        if (!cmd.isBlank()) {
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), cmd);
            plugin.getLangManager().send(player, "collectors.arrest-triggered", Map.of(
                    "%player%", player.getName()
            ));
        }
        return true;
    }

    private String resolveWaveName(int overdueDays) {
        ConfigurationSection sec = resolveWaveSection(overdueDays);
        return sec != null ? sec.getString("name", "Коллекторы") : "Коллекторы";
    }

    private ConfigurationSection resolveWaveSection(int overdueDays) {
        ConfigurationSection waves = plugin.getConfig().getConfigurationSection("collectors.waves");
        if (waves == null) return null;

        int bestKey = -1;
        for (String keyStr : waves.getKeys(false)) {
            try {
                int key = Integer.parseInt(keyStr);
                if (key <= overdueDays && key > bestKey) {
                    bestKey = key;
                }
            } catch (NumberFormatException ignored) {
            }
        }
        if (bestKey == -1) {
            return waves.getConfigurationSection("1");
        }
        return waves.getConfigurationSection(String.valueOf(bestKey));
    }
}
