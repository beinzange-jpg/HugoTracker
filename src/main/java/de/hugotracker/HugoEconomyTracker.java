package de.hugotracker;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerScoreEntry;
import net.minecraft.world.scores.Scoreboard;
import org.lwjgl.glfw.GLFW;

import java.text.DecimalFormat;
import java.util.Collection;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class HugoEconomyTracker implements ClientModInitializer {

    public static final EconomyStorage STORAGE = new EconomyStorage();
    private static final DecimalFormat MONEY_FORMAT = new DecimalFormat("#,##0.00");
    private static final Pattern SCOREBOARD_MONEY_PATTERN = Pattern.compile("(?i)(geld|kontostand|balance|coins|money)[^0-9]*([0-9.,]+)(k|m|b)?");
    private static KeyMapping openGuiKey;
    private Double lastKnownBalance = null;
    private int tickCounter = 0;

    @Override
    public void onInitializeClient() {
        STORAGE.load();

        openGuiKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
                "key.hugotracker.opengui",
                InputConstants.Type.KEYSYM,
                GLFW.GLFW_KEY_K,
                "category.hugotracker"
        ));

        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            String plainText = message.getString().replaceAll("§[0-9a-fk-or]", "");
            TransactionParser.parseMessage(plainText, overlay ? "ACTIONBAR" : "CHAT");
        });

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (client.level == null || client.player == null) return;

            while (openGuiKey.consumeClick()) {
                client.gui.setScreen(new TrackerDashboardScreen());
            }

            tickCounter++;
            if (tickCounter % 5 == 0) {
                TransactionParser.updateInventorySnapshot(client);
            }
            if (tickCounter >= 20) {
                tickCounter = 0;
                checkScoreboardBalance(client);
            }
        });

        HudRenderCallback.EVENT.register((guiGraphics, deltaTracker) -> {
            Minecraft client = Minecraft.getInstance();
            if (client.player == null || client.options.hideGui || client.screen instanceof TrackerDashboardScreen) return;

            double net = STORAGE.sessionIncome - STORAGE.sessionExpense;
            String netColor = net >= 0 ? "§a+" : "§c";

            int x = 8;
            int y = 8;
            guiGraphics.drawString(client.font, Component.literal("§6§lHugoTracker §7[K = GUI]"), x, y, 0xFFFFFF, true);
            guiGraphics.drawString(client.font, Component.literal("§aEinnahmen: +" + MONEY_FORMAT.format(STORAGE.sessionIncome) + "$"), x, y + 11, 0xFFFFFF, true);
            guiGraphics.drawString(client.font, Component.literal("§cAusgaben:  -" + MONEY_FORMAT.format(STORAGE.sessionExpense) + "$"), x, y + 21, 0xFFFFFF, true);
            guiGraphics.drawString(client.font, Component.literal("§fBilanz:    " + netColor + MONEY_FORMAT.format(net) + "$"), x, y + 31, 0xFFFFFF, true);
        });

        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> {
            dispatcher.register(ClientCommandManager.literal("tracker")
                .executes(context -> {
                    Minecraft client = Minecraft.getInstance();
                    client.execute(() -> client.gui.setScreen(new TrackerDashboardScreen()));
                    return 1;
                })
                .then(ClientCommandManager.literal("reset").executes(context -> {
                    STORAGE.resetSession();
                    context.getSource().sendFeedback(Component.literal("§eSession-Zähler wurde zurückgesetzt."));
                    return 1;
                }))
                .then(ClientCommandManager.literal("test")
                    .then(ClientCommandManager.argument("nachricht", StringArgumentType.greedyString())
                        .executes(context -> {
                            String testMsg = StringArgumentType.getString(context, "nachricht");
                            TransactionParser.parseMessage(testMsg, "TEST");
                            context.getSource().sendFeedback(Component.literal("§aTest-Nachricht verarbeitet!"));
                            return 1;
                        })
                    )
                )
            );
        });
    }

    private void checkScoreboardBalance(Minecraft client) {
        Scoreboard scoreboard = client.level.getScoreboard();
        Objective sidebar = scoreboard.getDisplayObjective(DisplaySlot.SIDEBAR);
        if (sidebar == null) return;

        Collection<PlayerScoreEntry> entries = scoreboard.listPlayerScores(sidebar);
        for (PlayerScoreEntry entry : entries) {
            String line = entry.owner().replaceAll("§[0-9a-fk-or]", "");
            Matcher matcher = SCOREBOARD_MONEY_PATTERN.matcher(line);
            if (matcher.find()) {
                double currentBalance = TransactionParser.parseAmountWithSuffix(matcher.group(2), matcher.group(3));
                if (lastKnownBalance != null && Math.abs(currentBalance - lastKnownBalance) > 0.01) {
                    double diff = currentBalance - lastKnownBalance;
                    if (!STORAGE.wasRecentlyLogged(Math.abs(diff))) {
                        STORAGE.addFullTransaction(Math.abs(diff), diff > 0, "Scoreboard-Diff", "Server", "Unbekannt", 1, line);
                    }
                }
                lastKnownBalance = currentBalance;
                break;
            }
        }
    }
}
