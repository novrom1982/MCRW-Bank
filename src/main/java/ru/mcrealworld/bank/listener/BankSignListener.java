package ru.mcrealworld.bank.listener;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.NamespacedKey;
import org.bukkit.Tag;
import org.bukkit.block.Block;
import org.bukkit.block.Sign;
import org.bukkit.block.sign.SignSide;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.SignChangeEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import io.papermc.paper.event.player.PlayerOpenSignEvent;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import ru.mcrealworld.bank.MCRWBankPlugin;
import ru.mcrealworld.bank.model.BankAccount;
import ru.mcrealworld.bank.model.CreditInfo;
import ru.mcrealworld.bank.model.PendingAction;
import ru.mcrealworld.bank.model.SignType;

import java.util.Map;
import java.util.UUID;

public class BankSignListener implements Listener {
    private final MCRWBankPlugin plugin;
    private final PlainTextComponentSerializer plain = PlainTextComponentSerializer.plainText();
    private final NamespacedKey keyType;
    private final NamespacedKey keyAmount;
    private final NamespacedKey keyOwnerUuid;
    private final NamespacedKey keyOwnerName;

    public BankSignListener(MCRWBankPlugin plugin) {
        this.plugin = plugin;
        this.keyType = new NamespacedKey(plugin, "sign_type");
        this.keyAmount = new NamespacedKey(plugin, "sign_amount");
        this.keyOwnerUuid = new NamespacedKey(plugin, "owner_uuid");
        this.keyOwnerName = new NamespacedKey(plugin, "owner_name");
    }

    private boolean isBankSign(Sign sign) {
        if (sign.getPersistentDataContainer().has(keyType, PersistentDataType.STRING)) {
            return true;
        }
        String line0 = plain.serialize(sign.getSide(org.bukkit.block.sign.Side.FRONT).line(0)).trim();
        return line0.equalsIgnoreCase("[Bank]");
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSignChange(SignChangeEvent event) {
        String rawLine0 = plain.serialize(event.line(0)).trim();
        if (!rawLine0.equalsIgnoreCase("[Bank]")) {
            return;
        }

        Player player = event.getPlayer();
        if (!player.hasPermission("mcrwbank.signs.create")) {
            plugin.getLangManager().send(player, "general.no-permission");
            event.setCancelled(true);
            return;
        }

        String rawLine1 = plain.serialize(event.line(1)).trim();
        SignType type = SignType.fromInput(rawLine1);
        if (type == null) {
            plugin.getLangManager().send(player, "signs.invalid-type");
            event.setCancelled(true);
            return;
        }

        double amount = 0.0;
        if (type.requiresAmount()) {
            String rawLine2 = plain.serialize(event.line(2)).trim().replace(" ", "").replace(",", ".");
            try {
                amount = Double.parseDouble(rawLine2);
            } catch (NumberFormatException e) {
                amount = -1.0;
            }
            if (amount <= 0.0) {
                plugin.getLangManager().send(player, "signs.missing-amount");
                event.setCancelled(true);
                return;
            }
        }

        Block block = event.getBlock();
        if (block.getState() instanceof Sign sign) {
            PersistentDataContainer pdc = sign.getPersistentDataContainer();
            pdc.set(keyType, PersistentDataType.STRING, type.getKey());
            pdc.set(keyAmount, PersistentDataType.DOUBLE, amount);
            pdc.set(keyOwnerUuid, PersistentDataType.STRING, player.getUniqueId().toString());
            pdc.set(keyOwnerName, PersistentDataType.STRING, player.getName());
            sign.update(true, false);
        }

        event.line(0, plugin.getLangManager().getComponent("sign-display.header", null));
        event.line(1, plugin.getLangManager().getComponent("sign-display." + type.getKey(), null));
        if (type.requiresAmount()) {
            event.line(2, Component.text(plugin.getLangManager().formatMoney(amount)));
        } else {
            event.line(2, Component.empty());
        }
        event.line(3, Component.empty());

        plugin.getLangManager().send(player, "signs.created", Map.of("%type%", type.getKey()));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSignOpen(PlayerOpenSignEvent event) {
        if (isBankSign(event.getSign())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSignBreak(BlockBreakEvent event) {
        Block block = event.getBlock();
        if (!Tag.ALL_SIGNS.isTagged(block.getType())) return;
        if (!(block.getState() instanceof Sign sign) || !isBankSign(sign)) return;

        Player player = event.getPlayer();
        if (plugin.getConfig().getBoolean("signs.protect-signs", true)) {
            if (!player.hasPermission("mcrwbank.signs.create") || !player.isSneaking()) {
                event.setCancelled(true);
                plugin.getLangManager().send(player, "signs.break-hint");
                return;
            }
        }
        plugin.getLangManager().send(player, "signs.removed");
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSignInteract(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        Block block = event.getClickedBlock();
        if (block == null || !Tag.ALL_SIGNS.isTagged(block.getType())) return;
        if (!(block.getState() instanceof Sign sign) || !isBankSign(sign)) return;

        event.setCancelled(true);
        Player player = event.getPlayer();

        PersistentDataContainer pdc = sign.getPersistentDataContainer();
        String rawType = pdc.get(keyType, PersistentDataType.STRING);
        double amount = pdc.getOrDefault(keyAmount, PersistentDataType.DOUBLE, 0.0);
        String ownerUuidStr = pdc.get(keyOwnerUuid, PersistentDataType.STRING);
        String ownerName = pdc.getOrDefault(keyOwnerName, PersistentDataType.STRING, "Банк");

        SignType type;
        if (rawType != null) {
            type = SignType.fromInput(rawType);
        } else {
            SignSide front = sign.getSide(org.bukkit.block.sign.Side.FRONT);
            type = SignType.fromInput(plain.serialize(front.line(1)));
            if (type != null && type.requiresAmount()) {
                String digits = plain.serialize(front.line(2)).replaceAll("[^0-9.]", "");
                try {
                    amount = Double.parseDouble(digits);
                } catch (NumberFormatException ignored) {
                }
            }
        }

        if (type == null) {
            plugin.getLangManager().send(player, "signs.broken-sign-data");
            return;
        }

        boolean freeForAll = (type == SignType.BALANCE || type == SignType.INFO || type == SignType.CREDIT
                || type == SignType.CLIMIT || type == SignType.CREDITINFO);
        if (!freeForAll && !player.hasPermission("mcrwbank.signs.use")) {
            plugin.getLangManager().send(player, "general.no-sign-permission");
            return;
        }

        switch (type) {
            case INFO -> plugin.getLangManager().send(player, "info-message");
            case CREDITINFO -> plugin.getLangManager().send(player, "credit-info-message");
            case BALANCE -> plugin.sendBalanceOverview(player);
            case DEPOSIT -> plugin.depositToBank(player, amount);
            case WITHDRAW -> plugin.withdrawFromBank(player, amount);
            case CLIMIT -> plugin.sendCreditLimitInfo(player);
            case DEFAULT -> handleDefaultPrompt(player);
            case CREDIT -> handleCreditPrompt(player, amount, ownerUuidStr, ownerName);
        }
    }

    private void handleDefaultPrompt(Player player) {
        BankAccount acc = plugin.getAccountStorage().getAccount(player.getUniqueId());
        if (acc.hasActiveCredit()) {
            plugin.getLangManager().send(player, "default-reset.blocked-active-credit");
            return;
        }
        if (acc.getBalance() <= 0.0001) {
            plugin.getLangManager().send(player, "default-reset.already-empty");
            return;
        }
        int timeout = plugin.getConfig().getInt("signs.confirm-timeout-seconds", 20);
        String token = plugin.createPendingAction(
                player.getUniqueId(), PendingAction.ActionType.DEFAULT_RESET, acc.getBalance(), null, null, timeout
        );
        plugin.getLangManager().send(player, "default-reset.confirm-prompt", Map.of(
                "%balance%", plugin.getLangManager().formatMoney(acc.getBalance()),
                "%seconds%", String.valueOf(timeout),
                "%token%", token
        ));
    }

    private void handleCreditPrompt(Player player, double amount, String ownerUuidStr, String ownerName) {
        if (ownerUuidStr == null) {
            plugin.getLangManager().send(player, "signs.broken-sign-data");
            return;
        }
        UUID lenderUuid;
        try {
            lenderUuid = UUID.fromString(ownerUuidStr);
        } catch (IllegalArgumentException e) {
            plugin.getLangManager().send(player, "signs.broken-sign-data");
            return;
        }

        if (lenderUuid.equals(player.getUniqueId())) {
            plugin.getLangManager().send(player, "credit.cannot-borrow-from-self");
            return;
        }

        BankAccount borrowerAcc = plugin.getAccountStorage().getAccount(player.getUniqueId());
        if (borrowerAcc.hasActiveCredit()) {
            double due = plugin.getCreditManager().getRemainingDue(borrowerAcc.getActiveCredit());
            plugin.getLangManager().send(player, "credit.already-active", Map.of(
                    "%total_due%", plugin.getLangManager().formatMoney(due)
            ));
            return;
        }

        double limit = plugin.getCreditManager().calculateCreditLimit(player.getUniqueId());
        if (amount > limit + 0.0001) {
            plugin.getLangManager().send(player, "credit.exceeds-limit", Map.of(
                    "%amount%", plugin.getLangManager().formatMoney(amount),
                    "%limit%", plugin.getLangManager().formatMoney(limit)
            ));
            return;
        }

        BankAccount lenderAcc = plugin.getAccountStorage().getAccount(lenderUuid);
        if (lenderAcc.getBalance() < amount) {
            plugin.getLangManager().send(player, "credit.lender-no-funds", Map.of(
                    "%lender%", ownerName,
                    "%amount%", plugin.getLangManager().formatMoney(amount)
            ));
            return;
        }

        int termDays = plugin.getConfig().getInt("credit.term-days", 10);
        double pct = plugin.getConfig().getDouble("credit.total-interest-percent", 10.0);
        double maxReturn = amount * (1.0 + pct / 100.0);
        int timeout = plugin.getConfig().getInt("signs.confirm-timeout-seconds", 20);

        String token = plugin.createPendingAction(
                player.getUniqueId(), PendingAction.ActionType.CREDIT_TAKE, amount, lenderUuid, ownerName, timeout
        );

        plugin.getLangManager().send(player, "credit.confirm-prompt", Map.of(
                "%lender%", ownerName,
                "%principal%", plugin.getLangManager().formatMoney(amount),
                "%days%", String.valueOf(termDays),
                "%percent%", String.valueOf((int) pct),
                "%max_return%", plugin.getLangManager().formatMoney(maxReturn),
                "%seconds%", String.valueOf(timeout),
                "%token%", token
        ));
    }
}

