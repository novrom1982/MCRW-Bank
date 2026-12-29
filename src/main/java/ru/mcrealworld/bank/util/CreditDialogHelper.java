package ru.mcrealworld.bank.util;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.text.event.ClickCallback;
import org.bukkit.entity.Player;
import ru.mcrealworld.bank.MCRWBankPlugin;
import ru.mcrealworld.bank.model.CityBank;
import ru.mcrealworld.bank.model.PendingAction;

import java.util.List;
import java.util.Map;

@SuppressWarnings("UnstableApiUsage")
public class CreditDialogHelper {

    public static void openCreditAmountDialog(MCRWBankPlugin plugin, Player player, CityBank bank, double limit) {
        int termDays = plugin.getConfig().getInt("credit.term-days", 10);
        int pct = (int) plugin.getConfig().getDouble("credit.total-interest-percent", 10.0);

        Map<String, String> ph = Map.of(
                "%bank%", bank.getName(),
                "%lender%", bank.getOwnerName(),
                "%limit%", plugin.getLangManager().formatMoney(limit),
                "%days%", String.valueOf(termDays),
                "%percent%", String.valueOf(pct)
        );

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(plugin.getLangManager().getComponent("credit-dialog.title", ph))
                        .body(List.of(
                                DialogBody.plainMessage(plugin.getLangManager().getComponent("credit-dialog.body", ph))
                        ))
                        .inputs(List.of(
                                DialogInput.text("amount", plugin.getLangManager().getComponent("credit-dialog.input-label", ph))
                                        .initial(String.valueOf((int) Math.min(10000, limit)))
                                        .maxLength(12)
                                        .build()
                        ))
                        .build())
                .type(DialogType.confirmation(
                        ActionButton.create(
                                plugin.getLangManager().getComponent("credit-dialog.confirm-btn", ph),
                                null,
                                150,
                                DialogAction.customClick((view, audience) -> {
                                    if (!(audience instanceof Player p)) return;
                                    String raw = view.getText("amount");
                                    double entered;
                                    try {
                                        entered = Double.parseDouble(raw.trim().replace(" ", "").replace(",", "."));
                                    } catch (Exception e) {
                                        entered = -1.0;
                                    }
                                    if (entered <= 0.0001) {
                                        plugin.getLangManager().send(p, "general.invalid-amount");
                                        return;
                                    }
                                    String token = plugin.createPendingAction(
                                            p.getUniqueId(),
                                            PendingAction.ActionType.CREDIT_TAKE,
                                            bank.getName(),
                                            entered,
                                            bank.getOwnerUuid(),
                                            bank.getOwnerName(),
                                            30
                                    );
                                    PendingAction action = plugin.consumePendingAction(p.getUniqueId(), token);
                                    if (action != null) {
                                        plugin.getCreditManager().executeConfirmedCredit(p, action);
                                    }
                                }, ClickCallback.Options.builder().uses(1).build())
                        ),
                        ActionButton.create(
                                plugin.getLangManager().getComponent("credit-dialog.cancel-btn", ph),
                                null,
                                150,
                                null
                        )
                ))
        );

        player.showDialog(dialog);
    }
}
