package de.hugotracker;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.text.DecimalFormat;
import java.util.*;
import java.util.stream.Collectors;

public class TrackerDashboardScreen extends Screen {

    private static final DecimalFormat MONEY_FMT = new DecimalFormat("#,##0.00");
    private int activeTab = 0;
    private String selectedPlayerKey = null;
    private int scrollOffset = 0;
    private String searchQuery = "";
    private EditBox searchField;

    public TrackerDashboardScreen() {
        super(Component.literal("HugoSMP Economy Tracker"));
    }

    @Override
    protected void init() {
        this.clearWidgets();
        int margin = 16;
        int w = this.width - margin * 2;
        int tabY = margin + 22;

        this.addRenderableWidget(Button.builder(Component.literal(activeTab == 0 ? "§6§l[ Übersicht ]" : "Übersicht"), b -> {
            activeTab = 0; scrollOffset = 0; this.init();
        }).bounds(margin + 10, tabY, 85, 18).build());

        this.addRenderableWidget(Button.builder(Component.literal(activeTab == 1 ? "§6§l[ Spieler ]" : "Spieler"), b -> {
            activeTab = 1; scrollOffset = 0; this.init();
        }).bounds(margin + 99, tabY, 80, 18).build());

        this.addRenderableWidget(Button.builder(Component.literal(activeTab == 2 ? "§6§l[ Items ]" : "Items"), b -> {
            activeTab = 2; scrollOffset = 0; this.init();
        }).bounds(margin + 183, tabY, 75, 18).build());

        int searchW = Math.min(165, Math.max(95, w - 280));
        this.searchField = new EditBox(this.font, margin + w - searchW - 10, tabY, searchW, 18, Component.literal("Suchen..."));
        this.searchField.setHint(Component.literal("§8Spieler / Item suchen..."));
        this.searchField.setValue(this.searchQuery);
        this.searchField.setResponder(text -> {
            this.searchQuery = text;
            this.scrollOffset = 0;
        });
        this.addRenderableWidget(this.searchField);

        int btnY = this.height - 26;
        this.addRenderableWidget(Button.builder(Component.literal("Session Reset"), b -> HugoEconomyTracker.STORAGE.resetSession())
                .bounds(this.width / 2 - 105, btnY, 100, 18).build());

        this.addRenderableWidget(Button.builder(Component.literal("Schließen"), b -> this.onClose())
                .bounds(this.width / 2 + 5, btnY, 100, 18).build());
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        if (verticalAmount < 0) scrollOffset++;
        else if (verticalAmount > 0 && scrollOffset > 0) scrollOffset--;
        return true;
    }

    private List<EconomyStorage.PlayerProfile> getFilteredPlayers() {
        String q = searchQuery.toLowerCase(Locale.ROOT).trim();
        return HugoEconomyTracker.STORAGE.playerProfiles.values().stream()
                .filter(p -> q.isEmpty()
                        || p.playerName.toLowerCase(Locale.ROOT).contains(q)
                        || p.tradedItems.keySet().stream().anyMatch(item -> item.toLowerCase(Locale.ROOT).contains(q)))
                .sorted((a, b) -> Double.compare((b.paidToMe + b.paidByMe), (a.paidToMe + a.paidByMe)))
                .collect(Collectors.toList());
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (activeTab == 1 && button == 0) {
            int margin = 16;
            int contentY = margin + 46;
            int listX = margin + 10;
            int listW = 145;
            List<EconomyStorage.PlayerProfile> profiles = getFilteredPlayers();

            for (int i = 0; i < profiles.size(); i++) {
                int idx = i + scrollOffset;
                if (idx >= profiles.size()) break;
                int itemY = contentY + 20 + i * 22;
                if (itemY + 20 > this.height - 35) break;

                if (mouseX >= listX && mouseX <= listX + listW && mouseY >= itemY && mouseY <= itemY + 20) {
                    selectedPlayerKey = profiles.get(idx).playerName.toLowerCase(Locale.ROOT);
                    return true;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public void render(GuiGraphics ctx, int mouseX, int mouseY, float delta) {
        this.renderBackground(ctx, mouseX, mouseY, delta);

        int margin = 16;
        int w = this.width - margin * 2;
        int h = this.height - margin * 2 - 18;
        ctx.fill(margin, margin, margin + w, margin + h, 0xD910131A);
        drawBorder(ctx, margin, margin, w, h, 0xFF3A4152);

        ctx.drawCenteredString(this.font, Component.literal("§6§lHUGOSMP VOLL-TRACKER & ANALYSE"), this.width / 2, margin + 7, 0xFFFFFF);

        int contentY = margin + 46;
        int contentH = (margin + h) - contentY - 8;

        if (activeTab == 0) {
            renderOverviewTab(ctx, margin + 10, contentY, w - 20, contentH);
        } else if (activeTab == 1) {
            renderPlayersTab(ctx, margin + 10, contentY, w - 20, contentH);
        } else if (activeTab == 2) {
            renderItemsTab(ctx, margin + 10, contentY, w - 20, contentH);
        }

        super.render(ctx, mouseX, mouseY, delta);
    }

    private void renderOverviewTab(GuiGraphics ctx, int x, int y, int w, int h) {
        EconomyStorage data = HugoEconomyTracker.STORAGE;
        double netTotal = data.totalIncome - data.totalExpense;
        double netSession = data.sessionIncome - data.sessionExpense;

        int cardH = 34;
        int gap = 6;
        int cardW = (w - gap * 3) / 4;

        drawKpiCard(ctx, x, y, cardW, cardH, "§7EINNAHMEN", "§a+" + MONEY_FMT.format(data.totalIncome) + "$", 0xFF2ECC71);
        drawKpiCard(ctx, x + (cardW + gap), y, cardW, cardH, "§7AUSGABEN", "§c-" + MONEY_FMT.format(data.totalExpense) + "$", 0xFFE74C3C);
        drawKpiCard(ctx, x + (cardW + gap) * 2, y, cardW, cardH, "§7NETTO BILANZ", (netTotal >= 0 ? "§a+" : "§c") + MONEY_FMT.format(netTotal) + "$", netTotal >= 0 ? 0xFF2ECC71 : 0xFFE74C3C);
        drawKpiCard(ctx, x + (cardW + gap) * 3, y, cardW, cardH, "§7SESSION", (netSession >= 0 ? "§e+" : "§c") + MONEY_FMT.format(netSession) + "$", 0xFFF1C40F);

        int chartY = y + cardH + 8;
        int chartH = Math.max(80, (h - cardH - 20) / 2);
        int halfW = (w - 8) / 2;

        drawCategoryBarChart(ctx, x, chartY, halfW, chartH, data.categoryTotals);
        drawHistoryLineChart(ctx, x + halfW + 8, chartY, halfW, chartH, data.balanceHistory);

        int listY = chartY + chartH + 8;
        int listH = (y + h) - listY;

        String q = searchQuery.toLowerCase(Locale.ROOT).trim();
        List<EconomyStorage.TransactionRecord> filteredTx = data.recentTransactions.stream()
                .filter(r -> q.isEmpty()
                        || (r.player != null && r.player.toLowerCase(Locale.ROOT).contains(q))
                        || (r.item != null && r.item.toLowerCase(Locale.ROOT).contains(q))
                        || (r.rawMessage != null && r.rawMessage.toLowerCase(Locale.ROOT).contains(q)))
                .collect(Collectors.toList());

        drawRecentTransactions(ctx, x, listY, w, listH, filteredTx);
    }

    private void renderPlayersTab(GuiGraphics ctx, int x, int y, int w, int h) {
        int listW = 145;
        ctx.fill(x, y, x + listW, y + h, 0xFF181C26);
        drawBorder(ctx, x, y, listW, h, 0xFF2C3344);
        ctx.drawString(this.font, Component.literal("§b§lSpieler (Klicken)"), x + 6, y + 6, 0xFFFFFF, true);

        List<EconomyStorage.PlayerProfile> profiles = getFilteredPlayers();

        if (profiles.isEmpty()) {
            ctx.drawString(this.font, Component.literal("§7Kein Treffer"), x + 6, y + 24, 0x888888, true);
            return;
        }

        boolean currentStillVisible = profiles.stream().anyMatch(p -> p.playerName.equalsIgnoreCase(selectedPlayerKey));
        if (selectedPlayerKey == null || !currentStillVisible) {
            selectedPlayerKey = profiles.get(0).playerName.toLowerCase(Locale.ROOT);
        }

        for (int i = 0; i < profiles.size(); i++) {
            int idx = i + scrollOffset;
            if (idx >= profiles.size()) break;
            EconomyStorage.PlayerProfile p = profiles.get(idx);
            int itemY = y + 20 + i * 22;
            if (itemY + 20 > y + h) break;

            boolean isSelected = p.playerName.equalsIgnoreCase(selectedPlayerKey);
            ctx.fill(x + 4, itemY, x + listW - 4, itemY + 20, isSelected ? 0xFF2D384D : 0xFF202533);
            ctx.drawString(this.font, Component.literal((isSelected ? "§e▶ " : "§f") + p.playerName), x + 8, itemY + 6, 0xFFFFFF, true);
        }

        int detailX = x + listW + 8;
        int detailW = w - listW - 8;
        ctx.fill(detailX, y, detailX + detailW, y + h, 0xFF181C26);
        drawBorder(ctx, detailX, y, detailW, h, 0xFF2C3344);

        EconomyStorage.PlayerProfile active = HugoEconomyTracker.STORAGE.playerProfiles.get(selectedPlayerKey);
        if (active == null) return;

        double netWithPlayer = active.paidToMe - active.paidByMe;
        ctx.drawString(this.font, Component.literal("§6§lSpieler-Akte: §f" + active.playerName + " §7(" + active.dealCount + " Deals)"), detailX + 10, y + 8, 0xFFFFFF, true);
        ctx.drawString(this.font, Component.literal("§aHat mir gezahlt: +" + MONEY_FMT.format(active.paidToMe) + "$   §cAn ihn gezahlt: -" + MONEY_FMT.format(active.paidByMe) + "$"), detailX + 10, y + 22, 0xFFFFFF, true);
        ctx.drawString(this.font, Component.literal("§7Netto-Bilanz mit ihm: " + (netWithPlayer >= 0 ? "§a+" : "§c") + MONEY_FMT.format(netWithPlayer) + "$  §8|  §7Letzter Deal: " + active.lastSeen), detailX + 10, y + 34, 0xFFFFFF, true);

