package de.hugotracker;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

public class EconomyStorage {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path CONFIG_DIR = FabricLoader.getInstance().getConfigDir().resolve("hugotracker");
    private static final File STATS_FILE = CONFIG_DIR.resolve("stats.json").toFile();
    private static final File CSV_FILE = CONFIG_DIR.resolve("voll_log.csv").toFile();

    public double totalIncome = 0;
    public double totalExpense = 0;
    public Map<String, Double> categoryTotals = new HashMap<>();
    public List<Double> balanceHistory = new ArrayList<>();
    public List<TransactionRecord> recentTransactions = new ArrayList<>();
    public Map<String, PlayerProfile> playerProfiles = new HashMap<>();
    public Map<String, ItemStat> itemStats = new HashMap<>();

    public transient double sessionIncome = 0;
    public transient double sessionExpense = 0;
    private transient double lastLoggedAmount = -1;
    private transient long lastLoggedTime = 0;

    public static class TransactionRecord {
        public String timestamp;
        public boolean isIncome;
        public double amount;
        public String category;
        public String player;
        public String item;
        public int itemCount;
        public String rawMessage;

        public TransactionRecord(String timestamp, boolean isIncome, double amount, String category, String player, String item, int itemCount, String rawMessage) {
            this.timestamp = timestamp;
            this.isIncome = isIncome;
            this.amount = amount;
            this.category = category;
            this.player = player;
            this.item = item;
            this.itemCount = itemCount;
            this.rawMessage = rawMessage;
        }
    }

    public static class PlayerProfile {
        public String playerName;
        public double paidToMe = 0;
        public double paidByMe = 0;
        public int dealCount = 0;
        public String lastSeen = "";
        public Map<String, Integer> tradedItems = new HashMap<>();
        public List<TransactionRecord> history = new ArrayList<>();

        public PlayerProfile(String name) {
            this.playerName = name;
        }
    }

    public static class ItemStat {
        public String itemName;
        public int boughtCount = 0;
        public int soldCount = 0;
        public double totalSpent = 0;
        public double totalEarned = 0;

        public ItemStat(String name) {
            this.itemName = name;
        }
    }

    public void addFullTransaction(double amount, boolean isIncome, String category, String player, String item, int itemCount, String rawMessage) {
        String fullTime = LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss"));

        if (isIncome) {
            totalIncome += amount;
            sessionIncome += amount;
            categoryTotals.put(category, categoryTotals.getOrDefault(category, 0.0) + amount);
        } else {
            totalExpense += amount;
            sessionExpense += amount;
            categoryTotals.put(category, categoryTotals.getOrDefault(category, 0.0) - amount);
        }

        balanceHistory.add(totalIncome - totalExpense);
        if (balanceHistory.size() > 40) balanceHistory.remove(0);

        String cleanMsg = rawMessage.replaceAll("^\\[.*?\\]\\s*", "");
        TransactionRecord rec = new TransactionRecord(fullTime, isIncome, amount, category, player, item, itemCount, cleanMsg);
        recentTransactions.add(0, rec);
        if (recentTransactions.size() > 100) recentTransactions.remove(recentTransactions.size() - 1);

        if (player != null && !player.isEmpty() && !player.equalsIgnoreCase("Unbekannt") && !player.equalsIgnoreCase("Server")) {
            String key = player.toLowerCase();
            PlayerProfile profile = playerProfiles.computeIfAbsent(key, k -> new PlayerProfile(player));
            profile.playerName = player;
            profile.dealCount++;
            profile.lastSeen = fullTime;
            if (isIncome) profile.paidToMe += amount;
            else profile.paidByMe += amount;

            if (item != null && !item.equals("Unbekannt")) {
                profile.tradedItems.put(item, profile.tradedItems.getOrDefault(item, 0) + Math.max(1, itemCount));
            }
            profile.history.add(0, rec);
            if (profile.history.size() > 50) profile.history.remove(profile.history.size() - 1);
        }

        if (item != null && !item.isEmpty() && !item.equals("Unbekannt")) {
            ItemStat stat = itemStats.computeIfAbsent(item, ItemStat::new);
            int count = Math.max(1, itemCount);
            if (isIncome) {
                stat.soldCount += count;
                stat.totalEarned += amount;
            } else {
                stat.boughtCount += count;
                stat.totalSpent += amount;
            }
        }

        lastLoggedAmount = amount;
        lastLoggedTime = System.currentTimeMillis();

        saveStats();
        appendCsv(fullTime, isIncome, amount, category, player, item, itemCount, cleanMsg);
    }

    public boolean wasRecentlyLogged(double amount) {
        return Math.abs(lastLoggedAmount - amount) < 0.01 && (System.currentTimeMillis() - lastLoggedTime) < 2000;
    }

    public void resetSession() {
        sessionIncome = 0;
        sessionExpense = 0;
    }

    private void appendCsv(String time, boolean isIncome, double amount, String category, String player, String item, int count, String msg) {
        try {
            CONFIG_DIR.toFile().mkdirs();
            boolean isNew = !CSV_FILE.exists();
            try (FileWriter writer = new FileWriter(CSV_FILE, true)) {
                if (isNew) {
                    writer.write("Zeitstempel;Typ;Betrag;Kategorie;Spieler;Item;Menge;Originalnachricht\n");
                }
                String type = isIncome ? "EINNAHME" : "AUSGABE";
                String safeMsg = msg.replace(";", ",").replace("\n", " ");
                writer.write(String.format("%s;%s;%.2f;%s;%s;%s;%d;%s\n",
                        time, type, amount, category,
                        player == null ? "Server" : player,
                        item == null ? "Unbekannt" : item,
                        count, safeMsg));
            }
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    public void saveStats() {
        try {
            CONFIG_DIR.toFile().mkdirs();
            try (FileWriter writer = new FileWriter(STATS_FILE)) {
                GSON.toJson(this, writer);
            }
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    public void load() {
        if (!STATS_FILE.exists()) return;
        try (FileReader reader = new FileReader(STATS_FILE)) {
            EconomyStorage loaded = GSON.fromJson(reader, EconomyStorage.class);
            if (loaded != null) {
                this.totalIncome = loaded.totalIncome;
                this.totalExpense = loaded.totalExpense;
                if (loaded.categoryTotals != null) this.categoryTotals = loaded.categoryTotals;
                if (loaded.balanceHistory != null) this.balanceHistory = loaded.balanceHistory;
                if (loaded.recentTransactions != null) this.recentTransactions = loaded.recentTransactions;
                if (loaded.playerProfiles != null) this.playerProfiles = loaded.playerProfiles;
                if (loaded.itemStats != null) this.itemStats = loaded.itemStats;
            }
        } catch (IOException e) {
            e.printStackTrace();
        }
    }
}
