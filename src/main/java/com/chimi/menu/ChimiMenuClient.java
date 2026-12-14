package com.chimi.menu;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class ChimiMenuClient implements ClientModInitializer {
    public static final String ID = "chimismenu";
    public static final EconomyCore.Session session = new EconomyCore.Session();
    public static EconomyCore.Auction auction;
    public static ItemStack auctionStack = ItemStack.EMPTY;
    public static final java.util.List<Double> history = new java.util.ArrayList<>();
    public static long sessionStart;
    public record RecentPayment(String player, double amount, boolean incoming) {}
    public static final java.util.List<RecentPayment> recent = new java.util.ArrayList<>();
    private static double lastProfit = Double.NaN;
    /** Last chat line that contained the word "paid", and whether it was understood as a payment. Shown in the Auction menu. */
    public static String lastPaidLine = "";
    public static boolean lastPaidParsed;
    // Auction waiting out its start delay.
    private static String pendingPrize;
    private static long pendingDuration, pendingStartMillis;
    private static double pendingMinBid, pendingWorth;
    private static KeyMapping openKey, nextSongKey, prevSongKey, auctionKey, auctionToggleKey;
    private static int tickCounter;
    private static final Pattern API_KEY = Pattern.compile("(?i)^\\s*api key is:?\\s*(\\S+)");

    @Override
    public void onInitializeClient() {
        Config.load();
        try {
            if (Config.I.purchaseRegex != null && !Config.I.purchaseRegex.isBlank())
                EconomyCore.customPurchase = Pattern.compile(Config.I.purchaseRegex);
        } catch (Exception e) {
            BalanceTracker.status = "Bad purchaseRegex in config";
        }
        try {
            if (Config.I.sellRegex != null && !Config.I.sellRegex.isBlank())
                EconomyCore.customSale = Pattern.compile(Config.I.sellRegex);
        } catch (Exception e) {
            BalanceTracker.status = "Bad sellRegex in config";
        }

        KeyMapping.Category category = KeyMapping.Category.register(Identifier.fromNamespaceAndPath(ID, "main"));
        openKey = KeyMappingHelper.registerKeyMapping(
                new KeyMapping("key.chimismenu.open", InputConstants.Type.KEYSYM, InputConstants.KEY_G, category));

        nextSongKey = KeyMappingHelper.registerKeyMapping(
                new KeyMapping("key.chimismenu.next_song", InputConstants.Type.KEYSYM, InputConstants.KEY_RBRACKET, category));
        prevSongKey = KeyMappingHelper.registerKeyMapping(
                new KeyMapping("key.chimismenu.prev_song", InputConstants.Type.KEYSYM, InputConstants.KEY_LBRACKET, category));
        auctionKey = KeyMappingHelper.registerKeyMapping(
                new KeyMapping("key.chimismenu.auction", InputConstants.Type.KEYSYM, InputConstants.KEY_U, category));
        auctionToggleKey = KeyMappingHelper.registerKeyMapping(
                new KeyMapping("key.chimismenu.auction_toggle", InputConstants.Type.KEYSYM, InputConstants.KEY_K, category));
        SpotifyBridge.start();
        LiveChat.dataDir = FabricLoader.getInstance().getConfigDir().resolve("chimismenu");
        LiveChat.tiktokKey = Config.I.tiktokSignKey;
        ChatLog.init(FabricLoader.getInstance().getConfigDir().resolve("chimismenu"));
        LiveChat.load(); // chat saved when you last left the game

        net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents.COMMAND.register(command -> {
            if (command.toLowerCase().startsWith("sell")) sellUntil = System.currentTimeMillis() + 15_000;
        });
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            // keep watching while the sell window is open, and for 10 seconds after it closes
            long now = System.currentTimeMillis();
            if (now < sellUntil && mc.player != null && mc.player.containerMenu != mc.player.inventoryMenu) sellUntil = now + 10_000;
            while (openKey.consumeClick()) {
                if (mc.gui.screen() == null) mc.gui.setScreen(new ChimiScreen());
            }
            while (auctionKey.consumeClick()) {
                if (mc.gui.screen() == null) mc.gui.setScreen(new AuctionScreen());
            }
            while (auctionToggleKey.consumeClick()) {
                if (mc.gui.screen() == null) AuctionScreen.quickToggle(mc);
            }
            while (nextSongKey.consumeClick()) SpotifyBridge.send("next");
            while (prevSongKey.consumeClick()) SpotifyBridge.send("prev");
            if (Config.I.keysHud && mc.player != null) Keystrokes.update(mc);
            BalanceTracker.tick(mc, session.isActive());
            if (tickCounter % 4 == 0) ChatScanner.poll(mc, line -> onMessage(line, true, true));
            PopupScanner.poll(mc, line -> { notePopup(line); onMessage(line, true, false); }); // action bar, title, subtitle
            if (++tickCounter % 10 == 0) BalanceTracker.readSidebar(mc, session.isActive());
            if (tickCounter % 100 == 0 && session.isActive()) {
                history.add(profit());
                while (history.size() > 166) history.remove(0);
                recordSample();
            }
            if (tickCounter % 1200 == 0) { Config.save(); LiveChat.save(); }
            if (pendingPrize != null && System.currentTimeMillis() >= pendingStartMillis) {
                auction = new EconomyCore.Auction(pendingPrize, pendingDuration, pendingMinBid, pendingWorth);
                pendingPrize = null;
            }
            AuctionWinSound.update(WinCelebration.active() && Config.I.aucSounds);
            AuctionHologram.tick(mc);
            SnipeAlert.update();
        });

        ScreenEvents.AFTER_INIT.register((client, screen, w, h) -> {
            boolean ok = screen instanceof InventoryScreen
                    || (Config.I.bgAllScreens && screen instanceof AbstractContainerScreen<?>);
            if (!ok) return;
            ScreenEvents.afterBackground(screen).register((scr, g, mx, my, delta) ->
                    BackgroundManager.drawPanel(g, scr));
        });

        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
            LiveChat.revive();
            client.execute(() -> { ChatLog.restore(client); ChatScanner.reset(); PopupScanner.reset(); }); // the put-back lines must not be counted as new payments
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> { recordSample(); Config.save(); LiveChat.save(); BalanceTracker.resetAll(); ChatScanner.reset(); PopupScanner.reset(); AuctionWinSound.stopAll(); AuctionHologram.reset(); SnipeAlert.stop(); });
        ClientReceiveMessageEvents.CHAT.register((message, signed, sender, params, time) -> ChatLog.add(message.getString())); // player chat, saved only
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            if (overlay) notePopup(message.getString());
            onMessage(message.getString(), false, !overlay);
        });
        HudElementRegistry.addFirst(Identifier.fromNamespaceAndPath(ID, "block_outline"), BlockOutline::draw);
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(ID, "keystrokes"), Keystrokes::draw);
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(ID, "live_chat"), LiveHud::draw);
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(ID, "auction_hologram"), AuctionHologram::draw);
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(ID, "auction"), AuctionHud::draw);
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(ID, "snipe_alert"), SnipeAlert::draw);
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(ID, "profit"), ChimiMenuClient::drawHud);
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(ID, "spotify"), SpotifyBridge::drawHud);
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(ID, "lyrics"), Lyrics::draw);
        // Crosshair: "Vanilla" keeps the normal one, any other style replaces it.
        HudElementRegistry.replaceElement(VanillaHudElements.CROSSHAIR, original -> (g, delta) -> {
            if ("Vanilla".equals(Config.I.crossStyle)) original.extractRenderState(g, delta);
            else Crosshair.drawHud(g, delta);
        });
    }

    public static void startSession() {
        session.start();
        sessionStart = System.currentTimeMillis();
        history.clear();
        lastProfit = Double.NaN;
        BalanceTracker.beginSession(Minecraft.getInstance());
    }

    public static void stopSession() {
        recordSample();
        session.stop();
        Config.save();
    }

    /** Adds the change in profit since the last sample to today's total (saved to config). */
    public static void recordSample() {
        if (!session.isActive()) return;
        double p = profit();
        // Both ways of measuring (balance, payments) count from the session start, so a switch between them is just a correction.
        if (!Double.isNaN(p) && !Double.isNaN(lastProfit) && p != lastProfit) {
            Config.I.daily.merge(Config.today(), p - lastProfit, Double::sum);
        }
        if (!Double.isNaN(p)) lastProfit = p;
    }

    public static void queueAuction(String prize, long durationSeconds, double minBid, double worth, int delaySeconds) {
        pendingPrize = null;
        if (delaySeconds <= 0) {
            auction = new EconomyCore.Auction(prize, durationSeconds, minBid, worth);
            return;
        }
        pendingPrize = prize;
        pendingDuration = durationSeconds;
        pendingMinBid = minBid;
        pendingWorth = worth;
        pendingStartMillis = System.currentTimeMillis() + delaySeconds * 1000L;
        auction = null;
    }

    public static void cancelAuction() {
        pendingPrize = null;
        auction = null;
        auctionStack = ItemStack.EMPTY;
    }

    public static boolean auctionPending() { return pendingPrize != null; }
    public static String pendingPrize() { return pendingPrize; }
    public static long pendingSecondsLeft() { return Math.max(0, (pendingStartMillis - System.currentTimeMillis()) / 1000); }

    /** Profit per hour, or NaN for the first 10 seconds of a session. */
    public static double perHour() {
        double hours = (System.currentTimeMillis() - sessionStart) / 3_600_000.0;
        return hours < 10.0 / 3600 ? Double.NaN : profit() / hours;
    }

    /**
     * True when the profit shown is the real balance change. Falls back to the "X paid you" payments when the balance can't be
     * trusted: the sidebar only shows a rounded balance ("1.2M"), or it hasn't moved although a payment was received.
     */
    public static boolean usingBalance() {
        if (!BalanceTracker.hasBalance()) return false;
        if (session.hasPayments() && BalanceTracker.approx) return false;
        return !(BalanceTracker.profit() == 0 && session.profit() != 0);
    }

    public static double profit() {
        return usingBalance() ? BalanceTracker.profit() : session.profit();
    }

    private static final java.util.ArrayList<Object[]> handled = new java.util.ArrayList<>(); // {cleaned text, time}

    /** Lines are reported twice (message event and chat window): the second report of a line is skipped. */
    private static boolean seenBefore(String text, boolean fromChatWindow) {
        long now = System.currentTimeMillis();
        String key = EconomyCore.clean(text);
        handled.removeIf(o -> now - (Long) o[1] > 6000);
        if (!fromChatWindow) { handled.add(new Object[]{key, now}); return false; }
        for (int i = 0; i < handled.size(); i++) {
            if (handled.get(i)[0].equals(key)) { handled.remove(i); return true; }
        }
        return false;
    }

    // ---------- /sell watching ----------
    private static long sellUntil; // money messages count as sales until this time
    private static final Pattern SELL_MONEY = Pattern.compile(
            "(?:\\$\\s*|(?:earned|received|got)\\s+)([\\d,]*\\.?\\d+)\\s*([kmbt](?![a-z]))?(?!\\s*(?:shard|xp|exp))", Pattern.CASE_INSENSITIVE);
    private static final Pattern SELL_WORD = Pattern.compile("earn|sold|sell|sale|receiv|got|gain|^\\W*\\+", Pattern.CASE_INSENSITIVE);

    /** Any server message with money in it, shortly after /sell, whatever the exact wording is. */
    private static java.util.Optional<EconomyCore.Payment> sellMessage(String text) {
        if (System.currentTimeMillis() > sellUntil) return java.util.Optional.empty();
        String line = EconomyCore.clean(text);
        Matcher m = SELL_MONEY.matcher(line);
        if (!SELL_WORD.matcher(line).find() || !m.find()) return java.util.Optional.empty();
        String before = line.substring(0, m.start());
        if (before.contains(":") || before.contains("\u00bb")) return java.util.Optional.empty(); // a player talking
        return java.util.Optional.of(new EconomyCore.Payment("Sale", EconomyCore.parseAmount(m.group(1), m.group(2)), true, true));
    }

    // ---------- money popups (action bar / title / subtitle) ----------
    /** Last popup that looked like it could be money, and whether it was understood. Shown on the Profits page. */
    public static String lastPopupLine = "";
    public static boolean lastPopupParsed;
    private static String lastPopupText = "";
    private static long lastPopupAt;

    /** Remembers a popup for the Profits page (only ones with a number and a money-looking sign or symbol). */
    private static void notePopup(String text) {
        String line = EconomyCore.clean(text);
        if (line.isEmpty() || line.length() > 60) return;
        if (!line.matches("(?s).*\\d.*") || !line.matches("(?s).*[$+\\-\\u2212\\p{Sc}\\p{Co}].*")) return;
        lastPopupLine = line;
        lastPopupParsed = EconomyCore.parse(line).isPresent() || EconomyCore.parsePopup(line).isPresent();
    }

    /**
     * A line that is only money ("$1.2K", "+$500", a coin glyph and a number): how DonutSMP shows a sale. Servers resend an
     * action bar every second or two while it is on screen, so the same text arriving again within 1.2 s counts as one sale.
     */
    private static java.util.Optional<EconomyCore.Payment> popupMessage(String text) {
        var pop = EconomyCore.parsePopup(text);
        if (pop.isEmpty()) return pop;
        String key = EconomyCore.clean(text);
        long now = System.currentTimeMillis();
        boolean repeat = key.equals(lastPopupText) && now - lastPopupAt < 1200;
        lastPopupText = key;
        lastPopupAt = now;
        return repeat ? java.util.Optional.empty() : pop;
    }

    private static void onMessage(String text, boolean fromChatWindow, boolean log) {
        if (seenBefore(text, fromChatWindow)) return;
        if (log) ChatLog.add(text); // saved to config/chimismenu/chatlog.txt
        Matcher k = API_KEY.matcher(text);
        if (k.find()) {
            Config.I.apiKey = k.group(1);
            Config.save();
            return;
        }
        var payment = EconomyCore.parse(text);
        if (payment.isEmpty()) payment = sellMessage(text);
        if (payment.isEmpty()) payment = popupMessage(text);
        if (text.toLowerCase().contains("paid") || EconomyCore.clean(text).toLowerCase().contains("paid")) {
            lastPaidLine = EconomyCore.clean(text);
            lastPaidParsed = payment.isPresent();
        }
        if (payment.isPresent()) {
            var pm = payment.get();
            recent.add(0, new RecentPayment(pm.player(), pm.amount(), pm.incoming()));
            while (recent.size() > 20) recent.remove(recent.size() - 1);
            session.accept(payment.get());
            BalanceTracker.adjust(pm.incoming() ? pm.amount() : -pm.amount()); // so profit moves as soon as you sell
            if (auction != null) auction.accept(payment.get());
            return;
        }
        BalanceTracker.acceptChat(Minecraft.getInstance(), text, session.isActive());
    }

    private static void drawHud(GuiGraphicsExtractor g, DeltaTracker delta) {
        if (!Config.I.hudEnabled || !session.isActive()) return;
        Minecraft mc = Minecraft.getInstance();
        double profit = profit();
        double ph = perHour();
        String line = Config.I.profitText
                .replace("{profit}", (profit >= 0 ? "+" : "") + EconomyCore.format(profit))
                .replace("{perhour}", Double.isNaN(ph) ? "-" : EconomyCore.format(ph));
        int w = HudText.width(mc, line) + 8, h = 14;
        float sc = HudLayout.scale(0);
        int[] pos = HudLayout.pos(0, w, h, false);
        int x = Math.round(pos[0] / sc), y = Math.round(pos[1] / sc);
        g.pose().pushMatrix();
        g.pose().scale(sc, sc);
        HudShape.fill(g, x, y, w, h, 0x99000000);
        HudText.draw(g, mc, line, x + 4, y + 3, profit >= 0 ? 0xFF55FF55 : 0xFFFF5555);
        g.pose().popMatrix();
    }
}
