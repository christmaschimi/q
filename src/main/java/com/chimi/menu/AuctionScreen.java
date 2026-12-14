package com.chimi.menu;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Chimi Auction: pick any item from the list (or the one in your hand), set the length, minimum bid and amount, then start.
 * Open with U (or from the main menu). K starts / ends an auction with the saved settings.
 * The item you pick is what the floating block and the auction HUD show.
 */
public class AuctionScreen extends Screen {
    private static final int[] CHIP_SECONDS = {30, 60, 120, 300, 600};
    private static final String[] CHIP_LABELS = {"30s", "1m", "2m", "5m", "10m"};
    private static final int ROW_H = 16;

    /** One searchable item: its icon stack, display name and registry id. */
    private record Entry(Item item, ItemStack stack, String name, String search, String id) {}

    private static List<Entry> allItems;
    private static Map<String, Entry> byId;

    private static Entry selected;
    private static String query = "";
    private static boolean mineOnly;
    private static int scroll;                 // first visible row of the item list
    private static List<Entry> results = new ArrayList<>();
    private static String displayName = "";
    private static String status = "";
    private static boolean showOptions;

    private record Btn(String label, int x, int y, int w, int h, boolean active, int kind) {}
    private static final int DIMC = 0xFF9AA4C0, FIELD_BG = 0xFF0B1020;
    private static final int K_NORMAL = 0, K_START = 1, K_TOGGLE = 2, K_LINK = 3, K_ARROW = 4;
    private final List<Btn> btns = new ArrayList<>();
    private EditBox searchBox, durBox, minBox, amtBox, nameBox;
    private int px, py, pw, ph;
    private int lx, lw, rx, rw;
    private int slotY, durY, chipY, amtY, startY, toggleY, searchY, listY, listH, rows;
    private int boxHalf;

    public AuctionScreen() { super(Component.literal("Auction")); }

    // ---------- item list ----------
    private static List<Entry> all() {
        if (allItems != null) return allItems;
        List<Entry> list = new ArrayList<>();
        Map<String, Entry> ids = new HashMap<>();
        for (Item it : BuiltInRegistries.ITEM) {
            if (it == Items.AIR) continue;
            try {
                ItemStack st = new ItemStack(it);
                if (st.isEmpty()) continue;
                String name = st.getHoverName().getString();
                String full = BuiltInRegistries.ITEM.getKey(it).toString();
                String id = full.startsWith("minecraft:") ? full.substring("minecraft:".length()) : full;
                String search = (name + " " + id.replace('_', ' ').replace(':', ' ')).toLowerCase(Locale.ROOT);
                Entry e = new Entry(it, st, name, search, id);
                list.add(e);
                ids.put(id, e);
            } catch (Exception ignored) {
                // an item that can't be turned into a stack is simply left out of the list
            }
        }
        list.sort(Comparator.comparing(e -> e.name().toLowerCase(Locale.ROOT)));
        allItems = list;
        byId = ids;
        return list;
    }

    private static Entry selected() {
        if (selected == null && Config.I.aucItem != null && !Config.I.aucItem.isEmpty()) {
            all();
            selected = byId.get(Config.I.aucItem);
        }
        return selected;
    }

    private static Set<Item> inventoryItems() {
        Set<Item> set = new HashSet<>();
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return set;
        for (int i = 0; i < 36; i++) {
            ItemStack s = mc.player.getInventory().getItem(i);
            if (!s.isEmpty()) set.add(s.getItem());
        }
        return set;
    }

    private static void refilter() {
        String[] tok = query.toLowerCase(Locale.ROOT).trim().split("\\s+");
        Set<Item> mine = mineOnly ? inventoryItems() : null;
        List<Entry> out = new ArrayList<>();
        for (Entry e : all()) {
            if (mine != null && !mine.contains(e.item())) continue;
            boolean ok = true;
            for (String t : tok) {
                if (!t.isEmpty() && !e.search().contains(t)) { ok = false; break; }
            }
            if (ok) out.add(e);
        }
        if (!tok[0].isEmpty()) out.sort(Comparator.comparingInt(e -> e.search().startsWith(tok[0]) ? 0 : 1)); // stable: names that start with the search first
        results = out;
        clampScroll();
    }

    private static int visibleRows = 10;

    private static void clampScroll() {
        scroll = Math.max(0, Math.min(scroll, Math.max(0, results.size() - visibleRows)));
    }

    private static void choose(Entry e) {
        selected = e;
        AuctionHologram.preview(e.stack());
        Config.I.aucItem = e.id();
        Config.save();
        status = "";
    }

    private static void pick(int row) {
        int idx = scroll + row;
        if (idx < 0 || idx >= results.size()) return;
        choose(results.get(idx));
    }

    private static void useHeldItem() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        ItemStack held = mc.player.getMainHandItem();
        if (held.isEmpty()) { status = "Hold an item first."; return; }
        all();
        String full = BuiltInRegistries.ITEM.getKey(held.getItem()).toString();
        String id = full.startsWith("minecraft:") ? full.substring("minecraft:".length()) : full;
        Entry e = byId.get(id);
        if (e == null) { status = "That item isn't in the list."; return; }
        choose(e);
        if (held.getCount() > 1) { Config.I.aucCount = held.getCount(); Config.save(); }
    }

    // ---------- time and amount parsing ----------
    private static final Pattern TIME_PART = Pattern.compile("(\\d+)\\s*([hms]?)", Pattern.CASE_INSENSITIVE);

    /** 90, 90s, 2m, 1h30m, 1:30 and 1:02:03 all work. Anything unreadable gives def. Limited to 5 seconds - 24 hours. */
    public static int parseDuration(String raw, int def) {
        if (raw == null) return def;
        String s = raw.trim();
        if (s.isEmpty()) return def;
        long total = 0;
        try {
            if (s.contains(":")) {
                String[] p = s.split(":");
                for (String part : p) total = total * 60 + Long.parseLong(part.trim());
            } else {
                Matcher m = TIME_PART.matcher(s);
                boolean any = false;
                while (m.find()) {
                    any = true;
                    long n = Long.parseLong(m.group(1));
                    String u = m.group(2).toLowerCase(Locale.ROOT);
                    total += u.equals("h") ? n * 3600 : u.equals("m") ? n * 60 : n;
                }
                if (!any) return def;
            }
        } catch (NumberFormatException e) {
            return def;
        }
        return (int) Math.max(5, Math.min(86_400, total));
    }

    private static int parseCount(String raw) {
        try { return Math.max(1, Math.min(9999, Integer.parseInt(raw.trim()))); } catch (Exception e) { return 1; }
    }

    // ---------- shared actions (also used by the K key) ----------
    /** Starts an auction from the saved settings, or ends the running one. */
    public static void quickToggle(Minecraft mc) {
        var a = ChimiMenuClient.auction;
        if (a != null && !a.isOver()) { a.endNow(); return; }
        start(mc);
    }

    public static void start(Minecraft mc) {
        if (mc.player == null) return;
        Entry sel = selected();
        String base = !displayName.isBlank() ? displayName.trim() : sel != null ? sel.name() : "";
        if (base.isEmpty()) { status = "Pick an item from the list first."; return; }
        int count = Math.max(1, Config.I.aucCount);
        String prize = count > 1 ? count + "x " + base : base;
        ChimiMenuClient.auctionStack = sel == null ? ItemStack.EMPTY : sel.stack().copy();

        ChimiMenuClient.queueAuction(prize, parseDuration(Config.I.aucDuration, 120), ChimiScreen.parseMoney(Config.I.aucMin), 0, 0);
        status = "";
    }

    // ---------- build ----------
    private boolean shownRunning;

    private static boolean running() {
        var a = ChimiMenuClient.auction;
        return ChimiMenuClient.auctionPending() || (a != null && !a.isOver());
    }

    @Override
    protected void init() {
        if (MenuScale.apply(this)) { rebuildWidgets(); return; }
        btns.clear();
        searchBox = null;
        nameBox = null;
        pw = Math.min(width - 12, 440);
        ph = Math.min(height - 12, 240);
        px = (width - pw) / 2;
        py = (height - ph) / 2;
        lx = px + 14;
        lw = 170;
        rx = lx + lw + 14;
        rw = px + pw - 14 - rx;
        slotY = py + 26;
        durY = py + 74;
        chipY = durY + 22;
        amtY = chipY + 28;
        startY = amtY + 26;
        toggleY = startY + 42;
        boxHalf = (lw - 6) / 2;
        searchY = showOptions ? py + 140 : py + 18;
        listY = py + 42;
        rows = Math.max(3, (ph - 80) / ROW_H);
        listH = rows * ROW_H;
        visibleRows = rows;
        refilter();

        click("Use held item", lx + 24, slotY + 18, 90, 12, false, K_LINK, AuctionScreen::useHeldItem);

        durBox = field(lx, durY, lw, Config.I.aucDuration, v -> Config.I.aucDuration = v);
        int cw = (lw - 8) / 5;
        for (int i = 0; i < CHIP_SECONDS.length; i++) {
            String label = CHIP_LABELS[i];
            click(label, lx + i * (cw + 2), chipY, cw, 14, parseDuration(Config.I.aucDuration, 120) == CHIP_SECONDS[i], K_NORMAL,
                    () -> Config.I.aucDuration = label);
        }
        minBox = field(lx, amtY, boxHalf, Config.I.aucMin, v -> Config.I.aucMin = v);
        amtBox = field(lx + boxHalf + 6, amtY, boxHalf, String.valueOf(Config.I.aucCount), v -> Config.I.aucCount = parseCount(v));

        shownRunning = running();
        click(shownRunning ? "End auction" : "Start auction", lx, startY, lw, 20, true, K_START, () -> {
            if (ChimiMenuClient.auctionPending()) ChimiMenuClient.cancelAuction();
            else quickToggle(Minecraft.getInstance());
        });
        click("Sounds", lx, toggleY, 62, 12, Config.I.aucSounds, K_TOGGLE, () -> Config.I.aucSounds = !Config.I.aucSounds);
        click("In world", lx + 66, toggleY, 66, 12, Config.I.aucHolo, K_TOGGLE, () -> Config.I.aucHolo = !Config.I.aucHolo);
        click(showOptions ? "Items" : "Options", lx + 136, toggleY, 40, 12, false, K_LINK, () -> showOptions = !showOptions);

        if (!showOptions) {
            searchBox = field(rx, searchY, rw - 48, query, v -> { query = v; scroll = 0; refilter(); });
            click("Mine", rx + rw - 44, searchY + 1, 44, 16, mineOnly, K_NORMAL, () -> { mineOnly = !mineOnly; scroll = 0; });
            for (int i = 0; i < rows; i++) {
                final int row = i;
                addWidget(Button.builder(Component.empty(), b -> { pick(row); rebuildWidgets(); })
                        .bounds(rx, listY + i * ROW_H, rw - 14, ROW_H).build());
            }
            click("^", rx + rw - 12, listY, 11, 14, false, K_ARROW, () -> { scroll -= 3; clampScroll(); });
            click("v", rx + rw - 12, listY + listH - 14, 11, 14, false, K_ARROW, () -> { scroll += 3; clampScroll(); });
        } else {
            int half = (rw - 6) / 2, x2 = rx + half + 6;
            click("Theme: " + AuctionHud.theme().name(), rx, py + 28, half, 16, false, K_NORMAL,
                    () -> Config.I.aucTheme = Math.floorMod(Config.I.aucTheme + 1, AuctionHud.THEMES.length));
            click("Board: " + Config.I.aucBoard, x2, py + 28, half, 16, false, K_NORMAL,
                    () -> Config.I.aucBoard = Config.I.aucBoard % 5 + 1);
            click("Bid alerts", rx, py + 50, half, 12, Config.I.aucAlerts, K_TOGGLE, () -> Config.I.aucAlerts = !Config.I.aucAlerts);
            click("-", x2, py + 48, 16, 16, false, K_ARROW, () -> Config.I.aucHudScale = Math.max(5, Config.I.aucHudScale - 1));
            click("+", rx + rw - 16, py + 48, 16, 16, false, K_ARROW, () -> Config.I.aucHudScale = Math.min(20, Config.I.aucHudScale + 1));
            int size = Config.I.aucHoloSize;
            click("Item size " + size / 10 + "x", rx, py + 68, half, 16, false, K_NORMAL,
                    () -> Config.I.aucHoloSize = size >= 120 ? 20 : size + 20);
            click(Config.I.aucHoloFlat ? "Item: flat" : "Item: 3D", x2, py + 68, half, 16, false, K_NORMAL,
                    () -> Config.I.aucHoloFlat = !Config.I.aucHoloFlat);
            click("Test bid", rx, py + 88, half, 16, false, K_NORMAL, AuctionHud::testBid);
            click("Test win", x2, py + 88, half, 16, false, K_NORMAL, AuctionHud::testWin);
            click("+15s", rx, py + 108, half, 16, false, K_NORMAL, () -> {
                var a = ChimiMenuClient.auction;
                if (a != null) a.extend(15);
            });
            click("Cancel auction", x2, py + 108, half, 16, false, K_NORMAL, ChimiMenuClient::cancelAuction);
            nameBox = field(rx, searchY, rw, displayName, v -> displayName = v);
        }
    }

    /** A clickable area; it is drawn later by drawBtn. */
    private void click(String label, int x, int y, int w, int h, boolean active, int kind, Runnable r) {
        addWidget(Button.builder(Component.empty(), b -> { r.run(); Config.save(); rebuildWidgets(); }).bounds(x, y, w, h).build());
        btns.add(new Btn(label, x, y, w, h, active, kind));
    }

    private EditBox field(int x, int y, int w, String value, java.util.function.Consumer<String> onChange) {
        EditBox b = new EditBox(font, x + 5, y + 5, w - 10, 10, Component.empty());
        b.setBordered(false);
        b.setMaxLength(64);
        b.setValue(value);
        b.setResponder(onChange);
        addRenderableWidget(b);
        return b;
    }

    @Override
    public void tick() {
        super.tick();
        if (shownRunning != running()) rebuildWidgets();
    }

    // ---------- draw ----------
    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        AuctionHud.Theme th = AuctionHud.theme();
        Entry sel = selected();
        box(g, px, py, pw, ph, th.border(), th.bg());
        g.text(font, "Chimi Auction", lx, py + 10, th.accent());

        box(g, lx, slotY, 20, 20, th.border(), FIELD_BG);
        if (sel != null) g.item(sel.stack(), lx + 2, slotY + 2);
        g.text(font, fit(sel != null ? sel.name() : "Pick an item", lw - 26), lx + 24, slotY + 4, 0xFFFFFFFF);

        g.text(font, "Duration", lx, durY - 9, DIMC);
        box(g, lx, durY, lw, 18, th.border(), FIELD_BG);
        g.text(font, "Min bid", lx, amtY - 9, DIMC);
        box(g, lx, amtY, boxHalf, 18, th.border(), FIELD_BG);
        g.text(font, "Amount", lx + boxHalf + 6, amtY - 9, DIMC);
        box(g, lx + boxHalf + 6, amtY, boxHalf, 18, th.border(), FIELD_BG);

        // right column
        if (!showOptions) drawList(g, mx, my, th, sel);
        else {
            g.text(font, "Options", rx, py + 14, 0xFFFFFFFF);
            g.text(font, "Display name (optional)", rx, searchY - 9, DIMC);
            box(g, rx, searchY, rw, 18, th.border(), FIELD_BG);
            if (nameBox != null && nameBox.getValue().isEmpty()) g.text(font, "Uses the item name", rx + 5, searchY + 5, 0xFF5A6078);
        }

        super.extractRenderState(g, mx, my, delta);

        // buttons
        for (Btn b : btns) drawBtn(g, b, mx, my, th);
        String hs = "HUD " + (Config.I.aucHudScale / 10) + "." + (Config.I.aucHudScale % 10) + "x";
        if (showOptions) g.text(font, hs, rx + (rw - 6) / 2 + 6 + 20, py + 28 + 20 + 4, 0xFFE0E0E0);

        // hint + status
        g.text(font, fit("Every payment to you during the auction counts as a bid.", lw), lx, startY + 28, DIMC);
        var live = ChimiMenuClient.auction;
        String line = status;
        int lc = 0xFF5CE08A;
        if (line.isEmpty() && live != null && !live.isOver()) {
            long sl = live.secondsLeft();
            line = "LIVE " + sl / 60 + ":" + String.format("%02d", sl % 60) + " - " + live.bidders() + " bids";
            var top = live.leaderboard();
            if (!top.isEmpty()) line += " - * " + top.get(0).getKey() + "  $" + EconomyCore.format(top.get(0).getValue()) + " *";
            lc = 0xFFFFFFFF;
        } else if (line.isEmpty()) {
            line = "Ready. Bids come in as /pay " + (minecraft == null ? "" : payName(minecraft)) + " <amount>";
            lc = 0xFF6A7390;
        } else if (line.startsWith("Pick") || line.startsWith("Hold") || line.startsWith("That")) {
            lc = 0xFFFFB347;
        }
        g.text(font, fit(line, pw - 28), px + 14, py + ph - 14, lc);
    }

    private void drawList(GuiGraphicsExtractor g, int mx, int my, AuctionHud.Theme th, Entry sel) {
        box(g, rx, searchY, rw - 48, 18, th.border(), FIELD_BG);
        if (searchBox != null && searchBox.getValue().isEmpty()) g.text(font, "Search items", rx + 5, searchY + 5, 0xFF5A6078);

        box(g, rx, listY - 1, rw, listH + 2, th.border(), 0xFF080B14);
        clampScroll();
        for (int i = 0; i < rows; i++) {
            int idx = scroll + i;
            int y = listY + i * ROW_H;
            if (idx >= results.size()) break;
            Entry e = results.get(idx);
            boolean hover = mx >= rx && mx < rx + rw - 14 && my >= y && my < y + ROW_H;
            boolean isSel = sel != null && e.item() == sel.item();
            if (isSel) g.fill(rx + 1, y, rx + rw - 14, y + ROW_H, 0x44000000 | (th.accent() & 0xFFFFFF));
            else if (hover) g.fill(rx + 1, y, rx + rw - 14, y + ROW_H, 0x33FFFFFF);
            g.item(e.stack(), rx + 3, y);
            g.text(font, fit(e.name(), rw - 14 - 26), rx + 24, y + 4, isSel ? th.accent() : 0xFFE6E8F2);
        }
        if (results.isEmpty()) {
            String none = mineOnly ? "None of your items match. Turn off \"Mine\"." : "No items match that search.";
            g.text(font, fit(none, rw - 12), rx + 6, listY + 8, 0xFF9AA4C0);
        }
        // scroll thumb
        if (results.size() > rows) {
            int trackY = listY + 16, trackH = listH - 32;
            g.fill(rx + rw - 8, trackY, rx + rw - 5, trackY + trackH, 0x33FFFFFF);
            float frac = rows / (float) results.size();
            int thumbH = Math.max(8, Math.round(trackH * frac));
            int thumbY = trackY + Math.round((trackH - thumbH) * (scroll / (float) Math.max(1, results.size() - rows)));
            g.fill(rx + rw - 8, thumbY, rx + rw - 5, thumbY + thumbH, th.accent());
        }
        String info = results.isEmpty() ? "0 items" : (scroll + 1) + "-" + Math.min(results.size(), scroll + rows) + " of " + results.size();
        g.text(font, info, rx + (rw - font.width(info)) / 2, listY + listH + 6, DIMC);
    }

    private void drawBtn(GuiGraphicsExtractor g, Btn b, int mx, int my, AuctionHud.Theme th) {
        boolean hover = mx >= b.x() && mx < b.x() + b.w() && my >= b.y() && my < b.y() + b.h();
        int accent = th.accent();
        switch (b.kind()) {
            case K_START -> {
                int fill = hover ? mixWhite(accent, 0.18f) : accent;
                g.fill(b.x(), b.y(), b.x() + b.w(), b.y() + b.h(), fill);
                g.text(font, b.label(), b.x() + (b.w() - font.width(b.label())) / 2, b.y() + (b.h() - 8) / 2, 0xFF101018);
            }
            case K_TOGGLE -> {
                // a small switch, then the label
                int sx = b.x(), sy = b.y() + 1, sw = 20, sh = 10;
                g.fill(sx, sy, sx + sw, sy + sh, b.active() ? accent : 0xFF3A3F52);
                int kx = b.active() ? sx + sw - 9 : sx + 1;
                g.fill(kx, sy + 1, kx + 8, sy + sh - 1, 0xFFFFFFFF);
                g.text(font, b.label(), sx + sw + 5, b.y() + 2, hover ? 0xFFFFFFFF : 0xFFC8CCDC);
            }
            case K_LINK -> g.text(font, b.label(), b.x(), b.y() + 2, hover ? mixWhite(accent, 0.3f) : accent);
            case K_ARROW -> {
                g.fill(b.x(), b.y(), b.x() + b.w(), b.y() + b.h(), hover ? 0xFF3A4470 : 0xFF1A2236);
                g.text(font, b.label(), b.x() + (b.w() - font.width(b.label())) / 2, b.y() + (b.h() - 8) / 2, 0xFFFFFFFF);
            }
            default -> {
                int fill = b.active() ? (0xFF000000 | (blend(accent, 0xFF0B1020, 0.72f))) : 0xFF151B2E;
                if (hover) fill = mixWhite(fill, 0.12f);
                box(g, b.x(), b.y(), b.w(), b.h(), b.active() ? accent : 0xFF2A3350, fill);
                g.text(font, b.label(), b.x() + (b.w() - font.width(b.label())) / 2, b.y() + (b.h() - 8) / 2, b.active() ? accent : 0xFFE0E0E0);
            }
        }
    }

    /** The colour moved toward white by t (0 to 1). */
    private static int mixWhite(int c, float t) {
        return 0xFF000000 | blend(c, 0xFFFFFFFF, t);
    }

    /** A filled rectangle with a 1px border. */
    private static void box(GuiGraphicsExtractor g, int x, int y, int w, int h, int border, int fill) {
        g.fill(x, y, x + w, y + h, border);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, fill);
    }

    /** Shortens text with ".." so it fits in maxW pixels. */
    private String fit(String s, int maxW) {
        if (font.width(s) <= maxW) return s;
        while (s.length() > 1 && font.width(s + "..") > maxW) s = s.substring(0, s.length() - 1);
        return s + "..";
    }

    /** Your own player name, used in the "/pay <name> <amount>" hint. */
    private static String payName(Minecraft mc) {
        return mc.player != null ? mc.player.getName().getString() : "me";
    }

    private static int blend(int a, int b, float t) {
        int r = (int) (((a >> 16) & 255) * (1 - t) + ((b >> 16) & 255) * t);
        int gg = (int) (((a >> 8) & 255) * (1 - t) + ((b >> 8) & 255) * t);
        int bl = (int) ((a & 255) * (1 - t) + (b & 255) * t);
        return (r << 16) | (gg << 8) | bl;
    }

    /** Mouse wheel over the item list. (Written without @Override so it still compiles if the game changes the method's shape.) */
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (showOptions) return false;
        if (mouseX >= rx && mouseX < rx + rw && mouseY >= listY && mouseY < listY + listH) {
            scroll -= (int) Math.signum(scrollY) * 3;
            clampScroll();
            return true;
        }
        return false;
    }

    @Override
    public void removed() { Config.save(); MenuScale.restore(); super.removed(); }

    @Override
    public boolean isPauseScreen() { return false; }
}
