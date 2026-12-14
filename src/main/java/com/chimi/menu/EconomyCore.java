package com.chimi.menu;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Core logic with zero Minecraft dependencies, so it works on any version.
 * Feed it plain-text chat/system messages; it tracks payments, profit and auctions.
 */
public final class EconomyCore {
    private EconomyCore() {}

    // Amount like: 1000, 1,000, $1.5k, $ 150M, 2m, 3b. Any money symbol / glyph / spaces may sit in front of the number.
    private static final String AMOUNT = "[^\\p{L}\\p{N}]{0,12}?(\\d+(?:,\\d+)*(?:\\.\\d+)?)\\s*([kKmMbBtT](?![A-Za-z]))?";

    // "X paid you $Y" can sit anywhere in the line (ranks, [tags], arrows before it are fine), but not after a chat separator like
    // "Bob: " or "<Bob> ", so a player typing a fake payment in chat doesn't count.
    private static final Pattern RECEIVED =
            Pattern.compile("([A-Za-z0-9_.]{1,20})\\s+paid\\s+you\\b" + AMOUNT, Pattern.CASE_INSENSITIVE);
    private static final Pattern SENT =
            Pattern.compile("\\byou\\s+(?:paid|sent)\\s+([A-Za-z0-9_.]{1,20})\\s+" + AMOUNT, Pattern.CASE_INSENSITIVE);
    // Money you SPEND on things (shop, auction house, /buy ...), not paid to a player. Counts against profit just like a payment.
    // Group 1 = what you bought (or empty), then the amount. Several common wordings; add your own with "purchaseRegex" in the config.
    // "You bought 64 Diamond for $5,000" / "Purchased Elytra for $2M" / "You purchased x1 Totem for 150k"  (1 = item, 2 = number, 3 = suffix)
    private static final Pattern BOUGHT =
            Pattern.compile("\\b(?:you\\s+)?(?:bought|purchased|buy)\\s+(.{1,60}?)\\s+for\\s+" + AMOUNT, Pattern.CASE_INSENSITIVE);
    // "You paid $500 for Diamond" / "You spent $2K on Elytra"  (1 = number, 2 = suffix, 3 = item)
    private static final Pattern SPENT =
            Pattern.compile("\\byou\\s+(?:paid|spent)\\s+" + AMOUNT + "\\s+(?:for|on)\\s+(.{1,60})", Pattern.CASE_INSENSITIVE);
    // "$500 has been withdrawn from your account" / "$500 was deducted from your balance"  (1 = number, 2 = suffix)
    private static final Pattern WITHDRAWN =
            Pattern.compile(AMOUNT + "\\s+(?:has\\s+been|was|were)\\s+(?:withdrawn|deducted|taken|removed|charged)\\b", Pattern.CASE_INSENSITIVE);
    // Money you EARN by selling to the server (/sell, shop, auction house). Counts toward profit, but is never an auction bid.
    // Only YOUR sales: "You sold 64 Diamond for $5,000" / "Sold x1 Elytra for $2M" / "[Shop] Sold 3 Gold for 900"  (1 = item, 2 = number, 3 = suffix)
    private static final Pattern SOLD =
            Pattern.compile("(?:\\byou\\s+sold|^\\W*(?:\\[[^\\]]{1,24}\\]\\W*)?sold)\\s+(.{1,60}?)\\s+for\\s+" + AMOUNT, Pattern.CASE_INSENSITIVE);
    // "Your Elytra sold for $2M"  (1 = item, 2 = number, 3 = suffix)
    private static final Pattern YOUR_SOLD =
            Pattern.compile("\\byour\\s+(.{1,60}?)\\s+(?:has\\s+|was\\s+)?sold\\s+for\\s+" + AMOUNT, Pattern.CASE_INSENSITIVE);
    // "You earned $500 from selling Diamond" / "You received $2K for selling ..."  (1 = number, 2 = suffix)
    private static final Pattern EARNED =
            Pattern.compile("\\byou\\s+(?:earned|received|made|got)\\s+" + AMOUNT + "\\s+(?:for|from)\\s+(?:selling|a\\s+sale)\\b", Pattern.CASE_INSENSITIVE);
    /** Extra purchase pattern from the config (group 1 = number, group 2 = optional k/m/b). null = none. */
    public static volatile Pattern customPurchase;
    /** Extra sale pattern from the config ("sellRegex"; group 1 = number, group 2 = optional k/m/b). null = none. */
    public static volatile Pattern customSale;
    private static final Pattern CHAT_SEPARATOR = Pattern.compile("[\\p{L}\\p{N}_\\]]\\s*[:\u00BB>]");

    private static boolean fromChat(String text, int matchStart) {
        return CHAT_SEPARATOR.matcher(text.substring(0, matchStart)).find();
    }

    /** sale = money from selling to the server: counts toward profit, but is not a payment from a player (never an auction bid). */
    public record Payment(String player, double amount, boolean incoming, boolean sale) {
        public Payment(String player, double amount, boolean incoming) { this(player, amount, incoming, false); }
    }

    private static final String SMALL_CAPS_FROM =
            "ᴀʙᴄᴅᴇꜰɢʜɪᴊᴋʟᴍɴᴏᴘǫʀꜱᴛᴜᴠᴡʏᴢ";
    private static final String SMALL_CAPS_TO = "abcdefghijklmnopqrstuvwyz";

    /** Removes colour codes, fixes fancy fonts (small caps, full-width) and trims, so servers' styling can't hide a payment. */
    public static String clean(String message) {
        if (message == null) return "";
        String s = message.replaceAll("§[0-9a-fk-orA-FK-OR]", "");
        s = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFKC);
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            int k = SMALL_CAPS_FROM.indexOf(c);
            sb.append(k >= 0 ? SMALL_CAPS_TO.charAt(k) : c);
        }
        return sb.toString().strip();
    }

    public static double parseAmount(String number, String suffix) {
        double v = Double.parseDouble(number.replace(",", ""));
        if (suffix == null) return v;
        return switch (Character.toLowerCase(suffix.charAt(0))) {
            case 'k' -> v * 1_000;
            case 'm' -> v * 1_000_000;
            case 'b' -> v * 1_000_000_000;
            case 't' -> v * 1_000_000_000_000.0;
            default -> v;
        };
    }

    /** Short name for the Recent list: trims trailing punctuation and keeps it to 20 characters. */
    private static String label(String item) {
        String s = item.strip().replaceAll("[.!\\s]+$", "");
        if (s.isEmpty()) return "Purchase";
        return s.length() > 20 ? s.substring(0, 19) + "…" : s;
    }

    public static Optional<Payment> parse(String message) {
        String text = clean(message);
        try {
            Matcher in = RECEIVED.matcher(text);
            if (in.find() && !fromChat(text, in.start())) {
                return Optional.of(new Payment(in.group(1), parseAmount(in.group(2), in.group(3)), true));
            }
            Matcher out = SENT.matcher(text);
            if (out.find() && !fromChat(text, out.start())) {
                return Optional.of(new Payment(out.group(1), parseAmount(out.group(2), out.group(3)), false));
            }
            // Purchases (shop, auction house ...): money leaves your balance, so they count against profit like a payment you sent.
            Matcher b = BOUGHT.matcher(text);
            if (b.find() && !fromChat(text, b.start())) {
                return Optional.of(new Payment(label(b.group(1)), parseAmount(b.group(2), b.group(3)), false));
            }
            Matcher s = SPENT.matcher(text);
            if (s.find() && !fromChat(text, s.start())) {
                return Optional.of(new Payment(label(s.group(3)), parseAmount(s.group(1), s.group(2)), false));
            }
            Matcher w = WITHDRAWN.matcher(text);
            if (w.find() && !fromChat(text, w.start())) {
                return Optional.of(new Payment("Purchase", parseAmount(w.group(1), w.group(2)), false));
            }
            Pattern custom = customPurchase;
            if (custom != null) {
                Matcher c = custom.matcher(text);
                if (c.find() && !fromChat(text, c.start())) {
                    String suffix = c.groupCount() >= 2 ? c.group(2) : null;
                    return Optional.of(new Payment("Purchase", parseAmount(c.group(1), suffix), false));
                }
            }
            // Sales: money comes in, so they count toward profit (but not as an auction bid).
            Matcher sold = SOLD.matcher(text);
            if (sold.find() && !fromChat(text, sold.start())) {
                return Optional.of(new Payment("Sold " + label(sold.group(1)), parseAmount(sold.group(2), sold.group(3)), true, true));
            }
            Matcher yours = YOUR_SOLD.matcher(text);
            if (yours.find() && !fromChat(text, yours.start())) {
                return Optional.of(new Payment("Sold " + label(yours.group(1)), parseAmount(yours.group(2), yours.group(3)), true, true));
            }
            Matcher earned = EARNED.matcher(text);
            if (earned.find() && !fromChat(text, earned.start())) {
                return Optional.of(new Payment("Sale", parseAmount(earned.group(1), earned.group(2)), true, true));
            }
            // Short sale pop-ups such as "+$1.2K". The line must START with +$, so a player typing it in chat doesn't count.
            Matcher plus = Pattern.compile("^\\+\\s*\\$\\s*([\\d,]*\\.?\\d+)\\s*([kKmMbBtT](?![a-zA-Z]))?").matcher(text);
            if (plus.find()) {
                return Optional.of(new Payment("Sale", parseAmount(plus.group(1), plus.group(2)), true, true));
            }
            // "You earned $500 ..." with any wording after it. Needs the $ (so shards don't count) and must start the line.
            Matcher got = Pattern.compile("^\\W*you\\s+earned\\b[^0-9$]{0,6}\\$\\s*([\\d,]*\\.?\\d+)\\s*([kKmMbBtT](?![a-zA-Z]))?", Pattern.CASE_INSENSITIVE).matcher(text);
            if (got.find()) {
                return Optional.of(new Payment("Sale", parseAmount(got.group(1), got.group(2)), true, true));
            }
            Pattern sale = customSale;
            if (sale != null) {
                Matcher c = sale.matcher(text);
                if (c.find() && !fromChat(text, c.start())) {
                    String suffix = c.groupCount() >= 2 ? c.group(2) : null;
                    return Optional.of(new Payment("Sale", parseAmount(c.group(1), suffix), true, true));
                }
            }
        } catch (NumberFormatException ignored) {
            // "paid you" followed by something that isn't a number: not a payment
        }
        return Optional.empty();
    }

    // A popup that is ONLY money: "$1,234", "+$1.2K", "+ 1.2K", "-$500", or a coin glyph from the server's font then a number.
    // The whole line has to be that, so a player typing it in chat can't trigger it (chat lines always carry a name).
    // A money symbol ($, any currency sign, a custom-font glyph, a coin emoji) or a +/- sign is required, so plain numbers
    // (coordinates, health, ping) never count.
    private static final String SYM = "[\\p{Sc}\\p{Co}\\x{1F4B0}\\x{1FA99}\\x{1F4B5}]";
    private static final Pattern POPUP = Pattern.compile(
            "^(?<s1>[+\\-−])?\\s*(?<sym1>" + SYM + "{1,3})?\\s*(?<s2>[+\\-−])?\\s*"
                    + "(?<num>\\d[\\d,]*(?:\\.\\d+)?|\\.\\d+)\\s*(?<suf>[kKmMbBtT](?![A-Za-z]))?"
                    + "\\s*(?<sym2>" + SYM + "{1,3}|coins?|money|cash)?$", Pattern.CASE_INSENSITIVE);

    /** Money-only popup (action bar / title / chat line). Positive or "+" = a sale, "-" = a purchase. */
    public static Optional<Payment> parsePopup(String message) {
        String text = clean(message);
        if (text.isEmpty() || text.length() > 40) return Optional.empty();
        Matcher m = POPUP.matcher(text);
        if (!m.matches()) return Optional.empty();
        boolean sign = m.group("s1") != null || m.group("s2") != null;
        if (!sign && m.group("sym1") == null && m.group("sym2") == null) return Optional.empty();
        boolean negative = "-".equals(m.group("s1")) || "−".equals(m.group("s1"))
                || "-".equals(m.group("s2")) || "−".equals(m.group("s2"));
        try {
            double amount = parseAmount(m.group("num"), m.group("suf"));
            if (amount <= 0) return Optional.empty();
            return Optional.of(negative ? new Payment("Purchase", amount, false) : new Payment("Sale", amount, true, true));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }

    public static String format(double v) {
        double a = Math.abs(v);
        String[] suffix = {"", "K", "M", "B", "T"};
        double[] unit = {1, 1e3, 1e6, 1e9, 1e12};
        int i = 0;
        while (i < 4 && a >= unit[i + 1]) i++;
        // a value like 999,999.9 rounds up to "1000.00K": move it to the next unit instead
        if (i > 0 && i < 4 && Math.round(a / unit[i] * 100) >= 100000) i++;
        if (i == 0) return String.format("%.0f", v);
        return String.format("%.2f%s", v / unit[i], suffix[i]);
    }

    /** Live profit tracking for the HUD. Toggle with start()/stop(). */
    public static final class Session {
        private boolean active;
        private double received;
        private double sent;

        public void start() { active = true; received = 0; sent = 0; }
        public boolean hasPayments() { return received != 0 || sent != 0; }
        public void stop() { active = false; }
        public boolean isActive() { return active; }

        public void accept(Payment p) {
            if (!active) return;
            if (p.incoming()) received += p.amount(); else sent += p.amount();
        }

        public double profit() { return received - sent; }
        public double received() { return received; }
        public double sent() { return sent; }
    }

    /** One auction: highest total paid by a single player wins. */
    public static final class Auction {
        public final String prize;
        public final long durationSeconds;
        public final double minBid;
        public final double worth;
        private long endMillis;
        public volatile String lastBidPlayer = "";
        public volatile double lastBidAmount;
        public volatile long lastBidAt;
        private final Map<String, Double> totals = new HashMap<>();

        public Auction(String prize, long durationSeconds) { this(prize, durationSeconds, 0, 0); }

        public Auction(String prize, long durationSeconds, double minBid, double worth) {
            this.minBid = minBid;
            this.worth = worth;
            this.prize = prize;
            this.durationSeconds = durationSeconds;
            this.endMillis = System.currentTimeMillis() + durationSeconds * 1000;
        }

        public boolean isOver() { return System.currentTimeMillis() >= endMillis; }
        public void extend(long seconds) { if (!isOver()) endMillis += seconds * 1000; }
        public long millisSinceEnd() { return System.currentTimeMillis() - endMillis; }
        public void endNow() { endMillis = System.currentTimeMillis(); }
        public long secondsLeft() { return Math.max(0, (endMillis - System.currentTimeMillis()) / 1000); }

        public double pot() { return leaderboard().stream().mapToDouble(Map.Entry::getValue).sum(); }
        public int bidders() { return leaderboard().size(); }

        public void accept(Payment p) {
            if (p.incoming() && !p.sale() && !isOver()) {
                if (p.amount() < minBid) return; // under the minimum: skipped, not listed, no alert
                totals.merge(p.player(), p.amount(), Double::sum);
                lastBidPlayer = p.player();
                lastBidAmount = p.amount();
                lastBidAt = System.currentTimeMillis();
            }
        }

        public List<Map.Entry<String, Double>> leaderboard() {
            List<Map.Entry<String, Double>> list = new ArrayList<>();
            for (Map.Entry<String, Double> e : totals.entrySet()) if (e.getValue() >= minBid) list.add(e);
            list.sort((a, b) -> Double.compare(b.getValue(), a.getValue()));
            return list;
        }

        public Optional<Map.Entry<String, Double>> winner() {
            List<Map.Entry<String, Double>> lb = leaderboard();
            return lb.isEmpty() ? Optional.empty() : Optional.of(lb.get(0));
        }
    }
}
