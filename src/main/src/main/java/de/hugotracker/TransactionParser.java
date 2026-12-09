package de.hugotracker;

import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;

import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class TransactionParser {

    private static final Pattern HUGO_AH_SOLD = Pattern.compile(
            "(?i)^Auktion gekauft:\\s*([a-zA-Z0-9_]{3,16})\\s+hat\\s+([0-9]+)x\\s+(.+?)\\s+für\\s+\\$([0-9.,]+)(k|m|mio|b)?\\s+gekauft\\.?$"
    );
    private static final Pattern HUGO_AH_BOUGHT = Pattern.compile(
            "(?i)^(?:\\[HugoSMP\\]\\s*)?Du hast\\s+([0-9]+)x\\s+(.+?)\\s+von\\s+([a-zA-Z0-9_]{3,16})\\s+für\\s+\\$([0-9.,]+)(k|m|mio|b)?\\s+gekauft\\.?$"
    );
    private static final Pattern HUGO_PAY_IN = Pattern.compile(
            "(?i)^(?:\\[HugoSMP\\]\\s*)?([a-zA-Z0-9_]{3,16})\\s+hat dir\\s+\\$([0-9.,]+)(k|m|mio|b)?\\s+(?:gezahlt|überwiesen|gegeben)\\.?$"
    );
    private static final Pattern HUGO_PAY_OUT = Pattern.compile(
            "(?i)^(?:\\[HugoSMP\\]\\s*)?Du hast\\s+([a-zA-Z0-9_]{3,16})\\s+\\$([0-9.,]+)(k|m|mio|b)?\\s+(?:gezahlt|überwiesen|gegeben)\\.?$"
    );

    private static final Pattern AMOUNT_PATTERN = Pattern.compile("(?i)(?:\\$|€)\\s*([0-9.,]+)\\s*(k|m|mio|b)?|([0-9.,]+)\\s*(k|m|mio|b)?\\s*(?:\\$|€|coins|taler)");
    private static final Pattern INCOME_KEYWORDS = Pattern.compile("(?i)(erhalten|bekommen|verkauft|gutgeschrieben|eingezahlt|gewonnen|belohnung|received|sold|earned|\\+)");
    private static final Pattern EXPENSE_KEYWORDS = Pattern.compile("(?i)(bezahlt|gezahlt|gekauft|abgezogen|ausgegeben|verloren|gebühr|steuer|paid|bought|purchased|spent|withdrawn|-)");
    private static final Pattern ITEM_PATTERN = Pattern.compile("(?i)\\b([0-9]{1,4})\\s*x\\s*([a-zA-ZäöüÄÖÜß_ -]{2,30}?)(?=\\s+(?:für|for|an|von|im|in|auf|gekauft|verkauft|erhalten|bezahlt|\\$)|[.,!]|$)");

    private static Map<String, Integer> lastInventorySnapshot = new HashMap<>();
    private static String lastDetectedItem = "Unbekannt";
    private static int lastDetectedItemDiff = 0;
    private static long lastInventoryChangeTime = 0;

    public static void updateInventorySnapshot(Minecraft client) {
        if (client.player == null) return;
        Map<String, Integer> current = new HashMap<>();
        for (int i = 0; i < client.player.getInventory().getContainerSize(); i++) {
            ItemStack stack = client.player.getInventory().getItem(i);
            if (!stack.isEmpty()) {
                String name = stack.getHoverName().getString().replaceAll("§[0-9a-fk-or]", "");
                current.put(name, current.getOrDefault(name, 0) + stack.getCount());
            }
        }

        if (!lastInventorySnapshot.isEmpty()) {
            for (String item : current.keySet()) {
                int diff = current.get(item) - lastInventorySnapshot.getOrDefault(item, 0);
                if (diff != 0) {
                    lastDetectedItem = item;
                    lastDetectedItemDiff = Math.abs(diff);
                    lastInventoryChangeTime = System.currentTimeMillis();
                    break;
                }
            }
            for (String oldItem : lastInventorySnapshot.keySet()) {
                if (!current.containsKey(oldItem)) {
                    lastDetectedItem = oldItem;
                    lastDetectedItemDiff = lastInventorySnapshot.get(oldItem);
                    lastInventoryChangeTime = System.currentTimeMillis();
                    break;
                }
            }
        }
        lastInventorySnapshot = current;
    }

    public static void parseMessage(String rawMessage, String source) {
        String message = rawMessage.trim();

        if (message.matches("(?i)^\\[HugoSMP\\]\\s*Auktion mit .* erstellt\\.?$")) {
            return;
        }

        Matcher mAhSold = HUGO_AH_SOLD.matcher(message);
        if (mAhSold.find()) {
            String buyer = mAhSold.group(1);
            int count = Integer.parseInt(mAhSold.group(2));
            String item = mAhSold.group(3).trim();
            double amount = parseAmountWithSuffix(mAhSold.group(4), mAhSold.group(5));
            HugoEconomyTracker.STORAGE.addFullTransaction(amount, true, "Auktionshaus", buyer, item, count, "[" + source + "] " + message);
            return;
        }

        Matcher mAhBought = HUGO_AH_BOUGHT.matcher(message);
        if (mAhBought.find()) {
            int count = Integer.parseInt(mAhBought.group(1));
            String item = mAhBought.group(2).trim();
            String seller = mAhBought.group(3);
            double amount = parseAmountWithSuffix(mAhBought.group(4), mAhBought.group(5));
            HugoEconomyTracker.STORAGE.addFullTransaction(amount, false, "Auktionshaus", seller, item, count, "[" + source + "] " + message);
            return;
        }

        Matcher mPayIn = HUGO_PAY_IN.matcher(message);
        if (mPayIn.find()) {
            String sender = mPayIn.group(1);
            double amount = parseAmountWithSuffix(mPayIn.group(2), mPayIn.group(3));
            HugoEconomyTracker.STORAGE.addFullTransaction(amount, true, "Spieler (/pay)", sender, "Unbekannt", 1, "[" + source + "] " + message);
            return;
        }

        Matcher mPayOut = HUGO_PAY_OUT.matcher(message);
        if (mPayOut.find()) {
            String receiver = mPayOut.group(1);
            double amount = parseAmountWithSuffix(mPayOut.group(2), mPayOut.group(3));
            HugoEconomyTracker.STORAGE.addFullTransaction(amount, false, "Spieler (/pay)", receiver, "Unbekannt", 1, "[" + source + "] " + message);
            return;
        }

        if (message.matches("^<[^>]+>.*") || message.contains("»") || message.contains("->")) {
            if (!message.startsWith("[HugoSMP]")) {
                return;
            }
        }

        boolean isIncome = INCOME_KEYWORDS.matcher(message).find();
        boolean isExpense = EXPENSE_KEYWORDS.matcher(message).find();
        if (!isIncome && !isExpense) return;

        if (isIncome && isExpense) {
            Matcher mIn = INCOME_KEYWORDS.matcher(message);
            Matcher mEx = EXPENSE_KEYWORDS.matcher(message);
            if (mIn.find() && mEx.find()) {
                isIncome = mIn.start() < mEx.start();
                isExpense = !isIncome;
            }
        }

        Matcher amountMatcher = AMOUNT_PATTERN.matcher(message);
        double bestAmount = 0;
        if (amountMatcher.find()) {
            String num = amountMatcher.group(1) != null ? amountMatcher.group(1) : amountMatcher.group(3);
            String suf = amountMatcher.group(2) != null ? amountMatcher.group(2) : amountMatcher.group(4);
            bestAmount = parseAmountWithSuffix(num, suf);
        }

        if (bestAmount > 0) {
            String category = detectCategory(message);
            String item = "Unbekannt";
            int itemCount = 1;

            Matcher itemMatcher = ITEM_PATTERN.matcher(message);
            if (itemMatcher.find()) {
                itemCount = Integer.parseInt(itemMatcher.group(1));
                item = itemMatcher.group(2).trim();
            } else if (System.currentTimeMillis() - lastInventoryChangeTime < 2500 && !lastDetectedItem.equals("Unbekannt")) {
                item = lastDetectedItem;
                itemCount = lastDetectedItemDiff;
            }

            HugoEconomyTracker.STORAGE.addFullTransaction(bestAmount, isIncome, category, "Server", item, itemCount, "[" + source + "] " + message);
        }
    }

    private static String detectCategory(String msg) {
        String lower = msg.toLowerCase();
        if (lower.contains("auktion") || lower.contains("ah")) return "Auktionshaus";
        if (lower.contains("order")) return "Orders";
        if (lower.contains("sellmulti") || lower.contains("verkauft")) return "Shop / Sell";
        if (lower.contains("shop") || lower.contains("gekauft")) return "Shop";
        if (lower.contains("vote") || lower.contains("keyall") || lower.contains("belohnung")) return "Belohnungen";
        return "Sonstiges";
    }

    public static double parseAmountWithSuffix(String rawNum, String suffix) {
        double val = parseGermanOrEnglishNumber(rawNum);
        if (suffix != null) {
            if (suffix.equalsIgnoreCase("k")) val *= 1_000;
            else if (suffix.equalsIgnoreCase("m") || suffix.equalsIgnoreCase("mio")) val *= 1_000_000;
            else if (suffix.equalsIgnoreCase("b")) val *= 1_000_000_000;
        }
        return val;
    }

    public static double parseGermanOrEnglishNumber(String raw) {
        try {
            if (raw.contains(",") && raw.contains(".")) {
                if (raw.lastIndexOf(",") > raw.lastIndexOf(".")) {
                    raw = raw.replace(".", "").replace(",", ".");
                } else {
                    raw = raw.replace(",", "");
                }
            } else if (raw.contains(".")) {
                String[] parts = raw.split("\\.");
                if (parts[parts.length - 1].length() == 3) {
                    raw = raw.replace(".", "");
                }
            } else if (raw.contains(",")) {
                String[] parts = raw.split(",");
                if (parts[parts.length - 1].length() == 3) {
                    raw = raw.replace(",", "");
                } else {
                    raw = raw.replace(",", ".");
                }
            }
            return Double.parseDouble(raw);
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
