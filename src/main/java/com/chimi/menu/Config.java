package com.chimi.menu;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.nio.file.Files;
import java.nio.file.Path;

/** Saved to config/chimismenu.json. Everything the Customize tab changes lives here. */
public final class Config {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("chimismenu.json");
    public static Config I = new Config();

    public int accent = 0xFFB48CFF;
    public String theme = "Amethyst";
    public int panelAlpha = 200;
    public boolean hudEnabled = true;
    public int hudCorner = 0; // 0 TL, 1 TR, 2 BL, 3 BR
    public String apiKey = "";      // DonutSMP API key (get it with /api in game)
    public String apiServerMatch = "donut"; // servers whose address contains this use the DonutSMP API
    // Used on every other server (e.g. Prism SMP): reads your balance from chat when /bal is shown.
    // Group 1 = number, group 2 = optional k/m/b suffix. Edit in config/chimismenu.json if the wording differs.
    public String balanceRegex = "(?i)^\\s*(?:your\\s+)?(?:balance|bal|money)\\s*(?:is|:|-)?\\s*\\$?([\\d,]*\\.?\\d+)\\s*([kKmMbB])?";
    public boolean bgEnabled = true;
    public String bgImage = "";        // file name inside config/chimismenu/backgrounds
    public int bgDim = 80;             // 0-255 darkness over the image
    public boolean bgAllContainers = false; // old setting, no longer used
    public boolean bgAllScreens = true;     // true = every inventory-style screen (crafting, chests, furnace, creative...)
    public boolean useApi = false; // optional DonutSMP API; off by default (sidebar + /bal are used instead)
    // Reads the balance line shown on the right-side scoreboard. Group 1 = number, group 2 = optional k/m/b.
    public String sidebarRegex = "(?i)(?:money|balance|bal|cash|coins?)[^\\d$]{0,12}\\$?\\s*([\\d,]*\\.?\\d+)\\s*([kKmMbB])?";
    public int pollSeconds = 20;    // balance refresh rate (API limit is 250 requests/min)
    // Optional extra pattern for purchase messages that count against profit (shop, auction house ...). Group 1 = number, group 2 = optional k/m/b.
    // Common wordings ("You bought X for $Y", "You spent $Y on X", "$Y was deducted") already work; use this if your server words it differently.
    public String purchaseRegex = "";
    public String sellRegex = "";          // extra "you sold something" chat pattern: group 1 = number, group 2 = optional k/m/b (counts toward profit)

    // ---- v1.3: texts you can edit in Customize ({profit} {perhour} / {title} {artist}) ----
    public String profitText = "Profit: {profit}";

    // ---- Spotify (Windows desktop app) ----
    public boolean spotifyEnabled = true;
    public boolean spotifyHud = true;
    public String spotifyPlayingText = "Now playing: {title} - {artist}";
    public String spotifyPausedText = "Paused: {title}";
    public String spotifyIdleText = "Spotify: nothing playing";
    public String spotifyColor = "White";
    public int spotifyCorner = 1; // 0 TL, 1 TR, 2 BL, 3 BR

    // ---- Spotify lyrics (Lyrics page) ----
    public String lyricsMode = "Off";         // Off, On screen, Around me
    public int lyricsLines = 3;               // rows in the on-screen box: 1, 3 or 5
    public int lyricsWidth = 260;             // width of the on-screen box in GUI pixels
    public String lyricsColor = "White";      // lines that are not being sung
    public String lyricsActiveColor = "Yellow"; // the line being sung
    public int lyricsOffsetMs = 500;          // timing nudge: + shows lines earlier. The song position is only estimated.
    public int lyricsSize = 10;               // "Around me" text size in tenths (10 = normal)
    public int lyricsDist = 30;               // "Around me" distance in tenths of a block (30 = 3 blocks)
    public boolean lyricsSpin = true;         // "Around me": lines slowly circle you
    public int lyricsX = -1, lyricsY = -1, lyricsScale = 10;

    // ---- Block outline ----
    public boolean outlineEnabled = false;          // old setting (was off by default), no longer used
    public boolean outlineOn = true;                // block highlight, on by default
    public String outlineStyle = "Outline+Fill";   // Outline+Fill, Fill only, Outline
    public String outlineThickness = "Normal";      // Thin, Normal, Thick, Chunky
    public String outlineFill = "Strong";           // Light, Medium, Strong (how strong the inside fill is)
    public String outlineColor = "Magenta";
    public String outlineFillColor = "Magenta";

    // ---- Crosshair ----
    public String crossStyle = "Vanilla";
    public String crossSize = "Medium";   // old Small/Medium/Big setting, only read to carry over to crossRadius
    public int crossRadius = -1;          // crosshair size in pixels from the centre (2-20); -1 = not set yet, use crossSize
    public String crossColor = "White";

    // ---- Auction (v1.4) ----
    public String aucMin = "0";       // minimum payment for an auction (e.g. 500K, 2M); smaller payments are ignored
    public int aucTheme = 0;          // index into AuctionHud.THEMES
    public int aucHudScale = 10;      // tenths: 10 = 1.0x
    public int aucBoard = 3;          // how many bidders the HUD shows
    public boolean aucAlerts = true;  // pop-up when someone bids / takes #1
    public int aucTimerIdx = 1;       // index into AuctionScreen.TIMERS
    public String hudShape = "Straight";   // Straight, Pixel, Rounded, Bubble, Pill, Chamfer
    public boolean themeFx = true;         // animated scenes for the holiday HUD themes (Customize > HUD theme > Holiday)
    public String hudFont = "Minecraft";   // Minecraft, Pixelify, Silkscreen, Tektur, Big Shoulders, Erica One, Outfit
    public double aucCosmicAt = 500_000_000;  // winning bid at or above this gets the COSMIC WIN show
    public String aucItem = "";       // item picked in the Auction menu (registry id, e.g. "diamond_sword")
    public boolean aucHolo = true;    // "Show in world": the floating spinning item in front of you
    public String aucDuration = "2m"; // auction length as typed in the Auction menu: 90, 90s, 2m, 1h30m, 1:30
    public int aucCount = 1;          // how many of the item are being auctioned (shown as "64x Stone")
    public boolean aucSounds = true;  // win sound and the snipe alarm
    public int aucWinVolume = 35;     // volume of the win sound, 0-100 (was always 100)
    public boolean aucHoloFlat = false; // true = the flat on-screen spinning picture instead of the real 3D item
    public int aucHoloSize = 60;      // tenths of a 16px icon: 60 = 6x (96px). 20 to 120
    public int aucHudX = -1;        // -1 = centred at the top
    public int aucHudY = 6;

    // ---- HUD layout (v1.4): x/y are screen pixels of the box's top-left, -1 = default corner. Scale is in tenths (10 = 1.0x) ----
    public int profitX = -1, profitY = -1, profitScale = 10;
    public int spotX = -1, spotY = -1, spotScale = 10;
    public boolean keysHud = false;   // keystrokes HUD (W A S D, LMB, RMB); turn on in Customize
    public int keysX = -1, keysY = -1, keysScale = 10;
    // which keystroke boxes are shown (Keys page)
    public boolean ksW = true, ksA = true, ksS = true, ksD = true, ksShift = true, ksCtrl = true, ksSpace = true, ksLmb = true, ksRmb = true, ksCps = true;
    public int menuScale = 100;      // menu size in percent (70 / 85 / 100 / 125 / 150)

    // ---- Live chat (v1.6): TikTok / Twitch / YouTube chat on screen ----
    public String liveTikTok = "";    // your TikTok username
    public String liveTwitch = "";    // your Twitch channel name
    public String liveYouTube = "";   // your YouTube live link
    public boolean liveHud = true;    // show the chat box in game
    public int liveX = -1, liveY = -1, liveScale = 10;
    public int liveLines = 8;         // most rows shown at once
    public int liveFade = 30;         // seconds until a message disappears; 0 = never
    public int liveWidth = 240;       // width of the chat box in pixels
    public String tiktokSignKey = ""; // Euler Stream API key (free) used for TikTok chat

    public java.util.Map<String, Double> daily = new java.util.TreeMap<>(); // yyyy-MM-dd -> profit earned that day

    public static String today() { return java.time.LocalDate.now().toString(); }

    public double dayTotal(int daysBack) {
        double sum = 0;
        java.time.LocalDate d = java.time.LocalDate.now();
        for (int i = 0; i < daysBack; i++) sum += daily.getOrDefault(d.minusDays(i).toString(), 0.0);
        return sum;
    }

    public static void load() {
        try {
            if (Files.exists(FILE)) I = GSON.fromJson(Files.readString(FILE), Config.class);
        } catch (Exception e) {
            I = new Config();
        }
        if (I == null) I = new Config();
        // the old default also showed profit per hour; it now shows just the +/- profit
        if ("Profit: {profit}  ({perhour}/h)".equals(I.profitText)) I.profitText = "Profit: {profit}";
    }

    public static void save() {
        try {
            Files.writeString(FILE, GSON.toJson(I));
        } catch (Exception ignored) {}
    }
}
