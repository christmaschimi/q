package com.chimi.menu;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Spotify lyrics. The song comes from {@link SpotifyBridge}; synced lyrics are looked up on LRCLIB (lrclib.net, free, no key)
 * by artist and title, and shown either in a box on screen or floating around your character.
 *
 * Timing: the Spotify window title says which song plays but not how far in it is, so the position is estimated: it starts at 0
 * when the title changes and only counts while Spotify plays. If it is a little off, the menu has Earlier / Later / Restart.
 */
public final class Lyrics {
    private Lyrics() {}

    public static final String[] MODES = {"Off", "On screen", "Around me"};

    private static final class Song {
        final long[] t;
        final String[] s;
        Song(long[] t, String[] s) { this.t = t; this.s = s; }
    }

    private static final Song NONE = new Song(new long[0], new String[0]);
    private static final Map<String, Song> CACHE = new ConcurrentHashMap<>();
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();
    private static final Pattern STAMP = Pattern.compile("\\[(\\d{1,3}):(\\d{2})(?:[.:](\\d{1,3}))?]");

    /** What the lyrics lookup is doing, for the menu. */
    public static volatile String status = "";

    private static final Object LOCK = new Object();
    private static volatile Song song;
    private static String songKey = "", requestedKey = "", artist = "", title = "";
    private static boolean playing;
    private static long baseMs, playSince;
    private static volatile long retryAt;
    private static volatile String note = "";

    // ---------- fed by SpotifyBridge ----------

    public static void onTrack(String a, String t) {
        String key = a + "|" + t;
        synchronized (LOCK) {
            if (key.equals(songKey)) return;
            songKey = key;
            artist = a;
            title = t;
            baseMs = 0;
            playSince = System.currentTimeMillis();
            song = null;
            status = "";
            requestedKey = "";
        }
    }

    public static void onPlaying(boolean p) {
        synchronized (LOCK) {
            if (p == playing) return;
            long now = System.currentTimeMillis();
            if (playing) baseMs += now - playSince; else playSince = now;
            playing = p;
        }
    }

    /** Menu "Restart": the song has just begun (or you restarted it), so count from 0 again. */
    public static void restart() {
        synchronized (LOCK) {
            baseMs = 0;
            playSince = System.currentTimeMillis();
        }
    }

    public static String currentSong() {
        synchronized (LOCK) {
            return songKey.isEmpty() ? "-" : (artist.isEmpty() ? title : artist + " - " + title);
        }
    }

    private static long positionMs() {
        synchronized (LOCK) {
            return baseMs + (playing ? System.currentTimeMillis() - playSince : 0) + Config.I.lyricsOffsetMs;
        }
    }

    // ---------- lookup ----------

    private static void ensureLoaded() {
        String key, a, t;
        synchronized (LOCK) {
            key = songKey;
            a = artist;
            t = title;
            if (key.isEmpty()) return;
            if (key.equals(requestedKey)) {
                if (retryAt == 0 || System.currentTimeMillis() < retryAt) return;
                retryAt = 0; // the last try couldn't reach the service: try again
            }
            requestedKey = key;
        }
        if (a.isEmpty()) { // an ad, or a title without an artist
            finish(key, NONE, "No lyrics for this one");
            return;
        }
        Song cached = CACHE.get(key);
        if (cached != null) {
            finish(key, cached, cached == NONE ? "No synced lyrics found" : "Synced lyrics loaded");
            return;
        }
        status = "Searching for lyrics...";
        Thread th = new Thread(() -> {
            try {
                note = "";
                Song r = lookup(a, t);
                CACHE.put(key, r);
                finish(key, r, r == NONE ? (note.isEmpty() ? "No synced lyrics found" : note) : "Synced lyrics loaded (" + r.s.length + " lines)");
            } catch (Exception e) {
                retryAt = System.currentTimeMillis() + 30_000;
                status = "Couldn't reach the lyrics service (retrying)";
            }
        }, "chimi-lyrics");
        th.setDaemon(true);
        th.start();
    }

    private static void finish(String key, Song s, String st) {
        synchronized (LOCK) {
            if (!key.equals(songKey)) return; // the song changed while we were looking
            song = s;
            status = st;
        }
    }

    private static Song lookup(String a, String t) throws Exception {
        Object o = getJson("https://lrclib.net/api/get?artist_name=" + enc(a) + "&track_name=" + enc(t));
        Song s = fromObject(o);
        if (s != null) return s;
        String clean = t.replaceAll("\\s*[(\\[][^)\\]]*[)\\]]", "").replaceAll("\\s+-\\s+.*$", "").trim();
        Object arr = getJson("https://lrclib.net/api/search?q=" + enc(a + " " + clean));
        for (Object e : MiniJson.list(arr)) {
            s = fromObject(e);
            if (s != null) return s;
        }
        return NONE;
    }

    private static Song fromObject(Object o) {
        if (o == null) return null;
        if (Boolean.TRUE.equals(MiniJson.at(o, "instrumental"))) note = "Instrumental, no lyrics";
        String lrc = MiniJson.str(MiniJson.at(o, "syncedLyrics"));
        if (lrc == null || lrc.isBlank()) return null;
        Song s = parse(lrc);
        return s.s.length == 0 ? null : s;
    }

    private static Object getJson(String url) throws Exception {
        HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                .header("User-Agent", "ChimisMenu (Minecraft Fabric mod)")
                .timeout(Duration.ofSeconds(10)).GET().build();
        HttpResponse<String> r = HTTP.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (r.statusCode() == 404) return null;
        if (r.statusCode() != 200) throw new IOException("HTTP " + r.statusCode());
        return MiniJson.parse(r.body());
    }

    private static String enc(String s) { return URLEncoder.encode(s, StandardCharsets.UTF_8); }

    /** "[01:23.45] words" lines (a line may carry several stamps), sorted by time. */
    private static Song parse(String lrc) {
        List<long[]> times = new ArrayList<>();
        List<String> texts = new ArrayList<>();
        for (String line : lrc.split("\\r?\\n")) {
            Matcher m = STAMP.matcher(line);
            List<Long> stamps = new ArrayList<>();
            int end = 0;
            while (m.find() && m.start() == end) {
                long ms = Long.parseLong(m.group(1)) * 60_000L + Long.parseLong(m.group(2)) * 1000L;
                String f = m.group(3);
                if (f != null) ms += Long.parseLong(f) * (f.length() == 1 ? 100 : f.length() == 2 ? 10 : 1);
                stamps.add(ms);
                end = m.end();
            }
            if (stamps.isEmpty()) continue;
            String text = line.substring(end).trim();
            for (long ms : stamps) { times.add(new long[]{ms, texts.size()}); texts.add(text); }
        }
        times.sort((x, y) -> Long.compare(x[0], y[0]));
        long[] t = new long[times.size()];
        String[] s = new String[times.size()];
        for (int i = 0; i < t.length; i++) { t[i] = times.get(i)[0]; s[i] = texts.get((int) times.get(i)[1]); }
        return new Song(t, s);
    }

    /** Index of the line being sung at pos, or -1 before the first line. */
    private static int indexAt(Song s, long pos) {
        int lo = 0, hi = s.t.length - 1, ans = -1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            if (s.t[mid] <= pos) { ans = mid; lo = mid + 1; } else hi = mid - 1;
        }
        return ans;
    }

    // ---------- settings helpers ----------

    public static int lines() { int n = Config.I.lyricsLines; return n == 1 || n == 5 ? n : 3; }
    public static int boxW() { return Math.max(120, Math.min(480, Config.I.lyricsWidth)); }
    public static int boxH() { return lines() * LINE_H + 6; }
    private static final int LINE_H = 11;

    // ---------- drawing ----------

    public static void draw(GuiGraphicsExtractor g, DeltaTracker delta) {
        Config c = Config.I;
        Minecraft mc = Minecraft.getInstance();
        if (!c.spotifyEnabled || "Off".equals(c.lyricsMode) || mc.player == null || mc.level == null) return;
        String st = SpotifyBridge.state;
        if (!st.equals("playing") && !st.equals("paused")) return;
        ensureLoaded();
        Song s = song;
        int idx = s == null || s == NONE ? -1 : indexAt(s, positionMs());
        if ("Around me".equals(c.lyricsMode)) drawAround(g, mc, delta, s, idx);
        else drawScreen(g, mc, s, idx);
    }

    /** Text to show instead of lyrics (searching, none found). Empty = show nothing. */
    private static String notice(Song s) {
        if (s == null) return status;
        if (s == NONE) return positionMs() < 6000 ? status : "";
        return "";
    }

    private static void drawScreen(GuiGraphicsExtractor g, Minecraft mc, Song s, int idx) {
        Config c = Config.I;
        int n = lines(), mid = n / 2;
        String[] rows = new String[n];
        int midColor = Palette.resolve(c.lyricsActiveColor);
        int other = Palette.withAlpha(Palette.resolve(c.lyricsColor), 0x99);
        boolean any = false;
        if (s == null || s == NONE) {
            rows[mid] = notice(s);
            midColor = 0xFFB0B0C8;
            any = rows[mid] != null && !rows[mid].isEmpty();
        } else {
            for (int i = 0; i < n; i++) {
                int li = idx - mid + i;
                String t = li >= 0 && li < s.s.length ? s.s[li] : "";
                if (i == mid && t.isEmpty() && idx >= 0) t = "..."; // instrumental gap
                rows[i] = t;
                if (!t.isEmpty()) any = true;
            }
        }
        if (!any) return;
        float sc = HudLayout.scale(5);
        int[] pos = HudLayout.pos(5, boxW(), boxH(), false);
        g.pose().pushMatrix();
        g.pose().scale(sc, sc);
        drawBox(g, mc, Math.round(pos[0] / sc), Math.round(pos[1] / sc), rows, mid, midColor, other);
        g.pose().popMatrix();
    }

    private static void drawBox(GuiGraphicsExtractor g, Minecraft mc, int x, int y, String[] rows, int mid, int midColor, int otherColor) {
        int w = boxW(), h = boxH();
        HudShape.fill(g, x, y, w, h, 0x99000000);
        for (int i = 0; i < rows.length; i++) {
            String t = rows[i];
            if (t == null || t.isEmpty()) continue;
            int tw = HudText.width(mc, t), max = w - 12;
            float f = tw > max ? (float) max / tw : 1f;
            g.pose().pushMatrix();
            g.pose().scale(f, f);
            HudText.draw(g, mc, t, Math.round((x + (w - tw * f) / 2f) / f), Math.round((y + 4 + i * LINE_H + (LINE_H - 9) * (1 - f)) / f), i == mid ? midColor : otherColor);
            g.pose().popMatrix();
        }
    }

    /** Sample for the HUD editor, same size and look as the real box. */
    public static void drawPreview(GuiGraphicsExtractor g, Minecraft mc, int x, int y) {
        int n = lines(), mid = n / 2;
        String[] sample = {"A line you already heard", "Another line before it", "The line being sung now", "The next line is here", "And one after that"};
        String[] rows = new String[n];
        for (int i = 0; i < n; i++) rows[i] = sample[(2 - mid) + i];
        drawBox(g, mc, x, y, rows, mid, Palette.resolve(Config.I.lyricsActiveColor), Palette.withAlpha(Palette.resolve(Config.I.lyricsColor), 0x99));
    }

    // ---------- "Around me": lines float in the world around your character ----------

    private record Floater(String text, double yaw, double h, long born, int dir) {}
    private static final List<Floater> FLOATERS = new ArrayList<>();
    private static final double LIFE = 9.0; // seconds a line stays
    private static final double[] SPREAD = {0, 1, -1, 2, -2};   // where the next line appears, in 35-degree steps from where you look
    private static final double[] HEIGHT = {-0.15, 0.25, -0.35, 0.05, -0.2};
    private static String seenKey = "";
    private static int lastIdx = -2;
    private static int spawned;

    private static void drawAround(GuiGraphicsExtractor g, Minecraft mc, DeltaTracker delta, Song s, int idx) {
        if (!mc.options.getCameraType().isFirstPerson()) return;
        Config c = Config.I;
        long now = System.currentTimeMillis();
        String key;
        synchronized (LOCK) { key = songKey; }
        boolean newSong = !key.equals(seenKey);
        if (newSong || idx < lastIdx) { // new song, or the song was restarted
            FLOATERS.clear();
            if (newSong) { spawned = 0; lastIdx = -2; }
            seenKey = key;
        }
        float pt = delta.getGameTimeDeltaPartialTick(true);
        double yaw = Math.toRadians(mc.player.getViewYRot(pt)), pit = Math.toRadians(mc.player.getViewXRot(pt));

        if (s == null || s == NONE) {
            String msg = notice(s);
            if (!msg.isEmpty() && (FLOATERS.isEmpty() || !FLOATERS.get(FLOATERS.size() - 1).text().equals(msg))) {
                FLOATERS.add(new Floater(msg, yaw, -0.2, now, 1));
            }
        } else if (idx != lastIdx) {
            if (idx >= 0 && !s.s[idx].isEmpty()) {
                int k = spawned++ % SPREAD.length;
                FLOATERS.add(new Floater(s.s[idx], yaw + Math.toRadians(35) * SPREAD[k], HEIGHT[k], now, k % 2 == 0 ? 1 : -1));
            }
        }
        lastIdx = idx;
        FLOATERS.removeIf(f -> (now - f.born()) / 1000.0 > LIFE);
        while (FLOATERS.size() > 7) FLOATERS.remove(0);
        if (FLOATERS.isEmpty()) return;

        double fx = -Math.sin(yaw) * Math.cos(pit), fy = -Math.sin(pit), fz = Math.cos(yaw) * Math.cos(pit);
        double rx = -Math.cos(yaw), rz = -Math.sin(yaw);
        double ux = -rz * fy, uy = rz * fx - rx * fz, uz = rx * fy;
        int W = mc.getWindow().getGuiScaledWidth(), H = mc.getWindow().getGuiScaledHeight();
        double focal = (H / 2.0) / Math.tan(Math.toRadians(ViewFov.degrees(mc, pt)) / 2);
        double radius = Math.max(1.5, Math.min(8, c.lyricsDist / 10.0));
        double textH = 0.16 * Math.max(4, Math.min(20, c.lyricsSize)) / 10.0; // height of a line in blocks
        int baseRgb = Palette.resolve(c.lyricsColor), activeRgb = Palette.resolve(c.lyricsActiveColor);

        for (int i = 0; i < FLOATERS.size(); i++) {
            Floater f = FLOATERS.get(i);
            boolean newest = i == FLOATERS.size() - 1;
            double age = (now - f.born()) / 1000.0;
            double a = f.yaw() + (c.lyricsSpin ? f.dir() * 0.35 * age : 0); // slowly circles you
            double vx = -Math.sin(a) * radius, vz = Math.cos(a) * radius, vy = f.h() + 0.06 * age;
            double d = vx * fx + vy * fy + vz * fz;
            if (d < 0.3) continue; // behind you
            double sx = W / 2.0 + (vx * rx + vz * rz) / d * focal;
            double sy = H / 2.0 - (vx * ux + vy * uy + vz * uz) / d * focal;
            String text = f.text();
            int tw = Math.max(1, HudText.width(mc, text));
            double sc = textH * (newest ? 1.25 : 1.0) * focal / (d * 9.0);
            sc = Math.min(sc, 0.8 * W / tw);
            if (sc < 0.25) continue;
            if (sx < -tw * sc || sx > W + tw * sc || sy < -40 || sy > H + 40) continue;
            double fade = Math.min(1, age / 0.35) * (age > LIFE - 2.0 ? Math.max(0, (LIFE - age) / 2.0) : 1);
            int alpha = (int) (255 * fade * (newest ? 1.0 : 0.8));
            if (alpha < 6) continue;
            g.pose().pushMatrix();
            g.pose().translate((float) sx, (float) sy);
            g.pose().scale((float) sc, (float) sc);
            g.fill(-tw / 2 - 3, -1, tw / 2 + 3, 10, ((alpha * 0x55 / 255) << 24));
            HudText.draw(g, mc, text, -tw / 2, 0, Palette.withAlpha(newest ? activeRgb : baseRgb, alpha));
            g.pose().popMatrix();
        }
    }
}
