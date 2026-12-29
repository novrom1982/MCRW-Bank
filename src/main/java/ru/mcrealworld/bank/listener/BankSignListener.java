package ru.mcrealworld.bank.listener;

import io.papermc.paper.event.player.PlayerOpenSignEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.NamespacedKey;
import org.bukkit.Tag;
import org.bukkit.block.Block;
import org.bukkit.block.Sign;
import org.bukkit.block.sign.Side;
import org.bukkit.block.sign.SignSide;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.SignChangeEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import ru.mcrealworld.bank.MCRWBankPlugin;
import ru.mcrealworld.bank.model.BankAccount;
import ru.mcrealworld.bank.model.CityBank;
import ru.mcrealworld.bank.model.CreditProfile;
import ru.mcrealworld.bank.model.PendingAction;
import ru.mcrealworld.bank.model.SignType;
import ru.mcrealworld.bank.util.CreditDialogHelper;

import java.util.Map;

public class BankSignListener implements Listener {
    private static final double MIN_RESERVE_FOR_CREDIT_SIGN = 1_000_000.0;

    private final MCRWBankPlugin plugin;
    private final PlainTextComponentSerializer plain = PlainTextComponentSerializer.plainText();
    private final NamespacedKey keyType;
    private final NamespacedKey keyAmount;
    private final NamespacedKey keyBankName;

    public BankSignListener(MCRWBankPlugin plugin) {
        this.plugin = plugin;
        this.keyType = new NamespacedKey(plugin, "sign_type");
        this.keyAmount = new NamespacedKey(plugin, "sign_amount");
        this.keyBankName = new NamespacedKey(plugin, "bank_name");
    }

    private boolean isBankSign(Sign sign) {
        if (sign.getPersistentDataContainer().has(keyType, PersistentDataType.STRING)) {
            return true;
        }
        String line0 = plain.serialize(sign.getSide(Side.FRONT).line(0)).trim();
        return line0.equalsIgnoreCase("[Bank]");
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSignChange(SignChangeEvent event) {
        String rawLine0 = plain.serialize(event.line(0)).trim();
        if (!rawLine0.equalsIgnoreCase("[Bank]")) {
            return;
        }

        Player player = event.getPlayer();
        if (!player.hasPermission("mcrwbank.bank.create")) {
            plugin.getLangManager().send(player, "general.no-permission");
            event.setCancelled(true);
            return;
        }

        CityBank ownerBank = plugin.getBankStorage().getBankByOwner(player.getUniqueId());
        if (ownerBank == null) {
            plugin.getLangManager().send(player, "banks.must-create-first");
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

        if (type == SignType.CREDIT) {
            BankAccount ownerAcc = plugin.getBankStorage().getAccount(ownerBank.getName(), player.getUniqueId());
            if (ownerAcc.getBalance() < MIN_RESERVE_FOR_CREDIT_SIGN) {
                plugin.getLangManager().send(player, "signs.credit-min-reserve", Map.of(
                        "%bank%", ownerBank.getName(),
                        "%required%", plugin.getLangManager().formatMoney(MIN_RESERVE_FOR_CREDIT_SIGN),
                        "%current%", plugin.getLangManager().formatMoney(ownerAcc.getBalance())
                ));
                event.setCancelled(true);
                return;
            }
        }

        String rawLine2 = plain.serialize(event.line(2)).trim().replace(" ", "").replace(",", ".");
        double amount = 0.0;
        if (!rawLine2.isEmpty()) {
            try {
                amount = Double.parseDouble(rawLine2);
            } catch (NumberFormatException e) {
                amount = -1.0;
            }
        }

        if (type.requiresAmount() && amount <= 0.0) {
            plugin.getLangManager().send(player, "signs.missing-amount");
            event.setCancelled(true);
            return;
        }
        if (type == SignType.CREDIT && !rawLine2.isEmpty() && amount <= 0.0) {
            plugin.getLangManager().send(player, "general.invalid-amount");
            event.setCancelled(true);
            return;
        }

        Block block = event.getBlock();
        if (block.getState() instanceof Sign sign) {
            PersistentDataContainer pdc = sign.getPersistentDataContainer();
            pdc.set(keyType, PersistentDataType.STRING, type.getKey());
            pdc.set(keyAmount, PersistentDataType.DOUBLE, Math.max(0.0, amount));
            pdc.set(keyBankName, PersistentDataType.STRING, ownerBank.getName());
            sign.update(true, false);
        }

        String bankLineFmt = plugin.getConfig().getString("signs.bank-line-format", "<gray>%bank%</gray>");
        event.line(0, plugin.getLangManager().getComponent("sign-display.header", null));
        event.line(1, plugin.getLangManager().getComponent("sign-display." + type.getKey(), null));

        if (amount > 0.0 && (type.requiresAmount() || type == SignType.CREDIT)) {
            event.line(2, Component.text(plugin.getLangManager().formatMoney(amount)));
        } else if (type == SignType.CREDIT) {
            event.line(2, plugin.getLangManager().getComponent("sign-display.credit-any-amount", null));
        } else {
            event.line(2, Component.empty());
        }
        event.line(3, plugin.getLangManager().parse(bankLineFmt, Map.of("%bank%", ownerBank.getName())));

        plugin.getLangManager().send(player, "signs.created", Map.of(
                "%type%", type.getKey(),
                "%bank%", ownerBank.getName()
        ));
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
            if (!player.hasPermission("mcrwbank.bank.create") || !player.isSneaking()) {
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
        String bankName = pdc.get(keyBankName, PersistentDataType.STRING);

        SignType type;
        if (rawType != null) {
            type = SignType.fromInput(rawType);
        } else {
            SignSide front = sign.getSide(Side.FRONT);
            type = SignType.fromInput(plain.serialize(front.line(1)));
            if (type != null && (type.requiresAmount() || type == SignType.CREDIT)) {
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

        if (type == SignType.INFO) {
            plugin.getLangManager().send(player, "info-message");
            return;
        }
        if (type == SignType.CREDITINFO) {
            plugin.getLangManager().send(player, "credit-info-message");
            return;
        }
        if (type == SignType.CLIMIT) {
            plugin.sendCreditLimitInfo(player);
            return;
        }

        CityBank bank = resolveBank(bankName);
        if (bank == null) {
            plugin.getLangManager().send(player, "signs.broken-sign-data");
            return;
        }

        switch (type) {
            case BALANCE -> plugin.sendSingleBankBalance(player, bank);
            case DEPOSIT -> plugin.depositToBank(player, bank, amount);
            case WITHDRAW -> plugin.withdrawFromBank(player, bank, amount);
            case DEFAULT -> handleDefaultPrompt(player, bank);
            case CREDIT -> handleCreditPrompt(player, bank, amount);
            default -> {
            }
        }
    }

    private CityBank resolveBank(String bankName) {
        if (bankName == null || bankName.isBlank()) {
            return null;
        }
        return plugin.getBankStorage().getBank(bankName);
    }

    private void handleDefaultPrompt(Player player, CityBank bank) {
        CreditProfile profile = plugin.getBankStorage().getCreditProfile(player.getUniqueId());
        if (profile.hasActiveCredit()) {
            plugin.getLangManager().send(player, "default-reset.blocked-active-credit");
            return;
        }
        BankAccount acc = plugin.getBankStorage().getAccount(bank.getName(), player.getUniqueId());
        if (acc.getBalance() <= 0.0001) {
            plugin.getLangManager().send(player, "default-reset.already-empty", Map.of("%bank%", bank.getName()));
            return;
        }
        int timeout = plugin.getConfig().getInt("signs.confirm-timeout-seconds", 20);
        String token = plugin.createPendingAction(
                player.getUniqueId(), PendingAction.ActionType.DEFAULT_RESET,
                bank.getName(), acc.getBalance(), null, null, timeout
        );
        plugin.getLangManager().send(player, "default-reset.confirm-prompt", Map.of(
                "%bank%", bank.getName(),
                "%balance%", plugin.getLangManager().formatMoney(acc.getBalance()),
                "%seconds%", String.valueOf(timeout),
                "%token%", token
        ));
    }

    private void handleCreditPrompt(Player player, CityBank bank, double amount) {
        if (bank.getOwnerUuid().equals(player.getUniqueId())) {
            plugin.getLangManager().send(player, "credit.cannot-borrow-from-self");
            return;
        }

        CreditProfile profile = plugin.getBankStorage().getCreditProfile(player.getUniqueId());
        if (profile.hasActiveCredit()) {
            double due = plugin.getCreditManager().getRemainingDue(profile.getActiveCredit());
            plugin.getLangManager().send(player, "credit.already-active", Map.of(
                    "%bank%", profile.getActiveCredit().getBankName(),
                    "%total_due%", plugin.getLangManager().formatMoney(due)
            ));
            return;
        }

        double limit = plugin.getCreditManager().calculateCreditLimit(player.getUniqueId());
        if (amount <= 0.0001) {
            CreditDialogHelper.openCreditAmountDialog(plugin, player, bank, limit);
            return;
        }

        if (amount > limit + 0.0001) {
            plugin.getLangManager().send(player, "credit.exceeds-limit", Map.of(
                    "%amount%", plugin.getLangManager().formatMoney(amount),
                    "%limit%", plugin.getLangManager().formatMoney(limit)
            ));
            return;
        }

        BankAccount lenderAcc = plugin.getBankStorage().getAccount(bank.getName(), bank.getOwnerUuid());
        if (lenderAcc.getBalance() < amount) {
            plugin.getLangManager().send(player, "credit.lender-no-funds", Map.of(
                    "%bank%", bank.getName(),
                    "%lender%", bank.getOwnerName(),
                    "%amount%", plugin.getLangManager().formatMoney(amount)
            ));
            return;
        }

        int termDays = plugin.getConfig().getInt("credit.term-days", 10);
        double pct = plugin.getConfig().getDouble("credit.total-interest-percent", 10.0);
        double maxReturn = amount * (1.0 + pct / 100.0);
        int timeout = plugin.getConfig().getInt("signs.confirm-timeout-seconds", 20);

        String token = plugin.createPendingAction(
                player.getUniqueId(), PendingAction.ActionType.CREDIT_TAKE,
                bank.getName(), amount, bank.getOwnerUuid(), bank.getOwnerName(), timeout
        );

        plugin.getLangManager().send(player, "credit.confirm-prompt", Map.of(
                "%bank%", bank.getName(),
                "%lender%", bank.getOwnerName(),
                "%principal%", plugin.getLangManager().formatMoney(amount),
                "%days%", String.valueOf(termDays),
                "%percent%", String.valueOf((int) pct),
                "%max_return%", plugin.getLangManager().formatMoney(maxReturn),
                "%seconds%", String.valueOf(timeout),
                "%token%", token
        ));
    }
}
