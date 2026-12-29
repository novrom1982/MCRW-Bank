package ru.mcrealworld.bank.util;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import ru.mcrealworld.bank.MCRWBankPlugin;

import java.io.File;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class LangManager {
    private final MCRWBankPlugin plugin;
    private final MiniMessage miniMessage = MiniMessage.miniMessage();
    private YamlConfiguration langConfig;

    public LangManager(MCRWBankPlugin plugin) {
        this.plugin = plugin;
        reload();
    }

    public void reload() {
        saveDefaultLang("ru_RU.yml");
        saveDefaultLang("en_US.yml");
        String lang = plugin.getConfig().getString("language", "ru_RU");
        File file = new File(plugin.getDataFolder(), "lang/" + lang + ".yml");
        if (!file.exists()) {
            file = new File(plugin.getDataFolder(), "lang/ru_RU.yml");
        }
        this.langConfig = YamlConfiguration.loadConfiguration(file);
    }

    private void saveDefaultLang(String fileName) {
        File out = new File(plugin.getDataFolder(), "lang/" + fileName);
        if (!out.exists()) {
            plugin.saveResource("lang/" + fileName, false);
        }
    }

    public Component parse(String raw, Map<String, String> placeholders) {
        String text = raw;
        if (placeholders != null) {
            for (Map.Entry<String, String> entry : placeholders.entrySet()) {
                text = text.replace(entry.getKey(), entry.getValue());
            }
        }
        return miniMessage.deserialize(text);
    }

    public Component getComponent(String path, Map<String, String> placeholders) {
        String raw = langConfig.getString(path, "<red>Missing lang: " + path + "</red>");
        return parse(raw, placeholders);
    }

    public void send(CommandSender target, String path) {
        send(target, path, null);
    }

    public void send(CommandSender target, String path, Map<String, String> placeholders) {
        if (langConfig.isList(path)) {
            List<String> lines = langConfig.getStringList(path);
            for (String line : lines) {
                target.sendMessage(parse(line, placeholders));
            }
            return;
        }
        String prefix = langConfig.getString("prefix", "");
        String msg = langConfig.getString(path, "<red>Missing lang: " + path + "</red>");
        target.sendMessage(parse(prefix + msg, placeholders));
    }

    public String formatMoney(double amount) {
        boolean decimals = plugin.getConfig().getBoolean("currency.show-decimals", false);
        String symbol = plugin.getConfig().getString("currency.symbol", "₽");
        DecimalFormatSymbols symbols = new DecimalFormatSymbols(Locale.US);
        symbols.setGroupingSeparator(' ');
        symbols.setDecimalSeparator('.');
        DecimalFormat df = new DecimalFormat(decimals ? "#,##0.00" : "#,##0", symbols);
        return df.format(amount) + " " + symbol;
    }
}
