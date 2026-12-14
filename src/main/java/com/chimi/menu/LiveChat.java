package com.chimi.menu;

import com.google.gson.Gson;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/**
 * Live stream chat (v1.6): TikTok, Twitch and YouTube chat messages collected into one list that the Live Chat HUD draws.
 * This class has no Minecraft code in it. Each platform is a Source (own thread) that calls push() for every chat message.
 */
public final class LiveChat {
    private LiveChat() {}

    public static final String[] NAMES = {"TikTok", "Twitch", "YouTube"};
    public static final String[] TAGS = {"TT", "TW", "YT"};
    public static final int[] COLORS = {0xFF25F4EE, 0xFFA970FF, 0xFFFF5A4F};
    public static final int IDLE = 0, CONNECTING = 1, CONNECTED = 2, ERROR = 3;

    public record Msg(int platform, String user, String text, int color, long time) {}

    private static final List<Msg> MSGS = new ArrayList<>();

    /** Folder for files the live chat needs (the TikTok helper script). Set at startup. */
    static volatile Path dataDir = Path.of(".");
    /** Optional Euler Stream key for TikTok (from config); passed to the helper. */
    static volatile String tiktokKey = "";

    static final Source[] SRC = {new TikTokBridge(), new TwitchChat(), new YouTubeChat()};

    static {
        Runtime.getRuntime().addShutdownHook(new Thread(() -> { save(); disconnectAll(); }, "chimi-live-shutdown"));
    }

    // ---------- saving (chat is kept in config/chimismenu/livechat.json) ----------
    private static final Gson GSON = new Gson();
    private static volatile boolean dirty;
    /** Messages loaded from the file that still need a fresh "shown at" time (see revive). */
    private static final Set<Msg> RESTORED = Collections.newSetFromMap(new IdentityHashMap<>());

    /** File layout: plain fields so the file is easy to read and survives code changes. */
    private static final class SavedMsg {
        int platform;
        String user;
        String text;
        int color;
        long time;
    }

    private static final class SavedChat {
        List<SavedMsg> messages = new ArrayList<>();
    }

    private static Path file() { return dataDir.resolve("livechat.json"); }

    /** Writes the chat to disk if anything changed since the last save. Safe to call often and from any thread. */
    public static void save() {
        if (!dirty) return;
        SavedChat out = new SavedChat();
        synchronized (MSGS) {
            for (Msg m : MSGS) {
                SavedMsg sm = new SavedMsg();
                sm.platform = m.platform();
                sm.user = m.user();
                sm.text = m.text();
                sm.color = m.color();
                sm.time = m.time();
                out.messages.add(sm);
            }
            dirty = false;
        }
        try {
            Path f = file();
            Files.createDirectories(f.getParent());
            Path tmp = f.resolveSibling("livechat.json.tmp");
            Files.writeString(tmp, GSON.toJson(out));
            try {
                Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (java.nio.file.AtomicMoveNotSupportedException e) {
                Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (Exception e) {
            dirty = true; // try again next time
        }
    }

    /** Reads the saved chat at game start. A missing or damaged file just means an empty chat. */
    public static void load() {
        try {
            Path f = file();
            if (!Files.exists(f)) return;
            SavedChat in = GSON.fromJson(Files.readString(f), SavedChat.class);
            if (in == null || in.messages == null) return;
            synchronized (MSGS) {
                List<Msg> loaded = new ArrayList<>();
                for (SavedMsg sm : in.messages) {
                    if (sm == null || sm.platform < 0 || sm.platform >= NAMES.length) continue;
                    String t = clean(sm.text, 160);
                    if (t.isEmpty()) continue;
                    String u = clean(sm.user, 24);
                    loaded.add(new Msg(sm.platform, u.isEmpty() ? "?" : u, t, sm.color, sm.time));
                }
                MSGS.addAll(0, loaded); // saved messages are older than anything that arrived since start
                RESTORED.addAll(loaded);
                while (MSGS.size() > 120) MSGS.remove(0);
            }
        } catch (Exception ignored) {
            // bad file: start with empty chat
        }
    }

    /**
     * Gives the messages loaded from the file a new "shown at" time, so they appear in the chat box when you join a world
     * (instead of being already faded out) and then fade normally. Called when joining a world.
     */
    public static void revive() {
        synchronized (MSGS) {
            if (RESTORED.isEmpty()) return;
            long now = System.currentTimeMillis();
            for (int i = 0; i < MSGS.size(); i++) {
                Msg m = MSGS.get(i);
                if (RESTORED.contains(m)) MSGS.set(i, new Msg(m.platform(), m.user(), m.text(), m.color(), now));
            }
            RESTORED.clear();
        }
    }

    // ---------- messages ----------
    public static void push(int platform, String user, String text, int color) {
        String u = clean(user, 24), t = clean(text, 160);
        if (t.isEmpty()) return;
        if (u.isEmpty()) u = "?";
        synchronized (MSGS) {
            MSGS.add(new Msg(platform, u, t, color, System.currentTimeMillis()));
            while (MSGS.size() > 120) MSGS.remove(0);
            dirty = true;
        }
    }

    /** The newest max messages, oldest first. */
    public static List<Msg> recent(int max) {
        synchronized (MSGS) {
            int from = Math.max(0, MSGS.size() - max);
            return new ArrayList<>(MSGS.subList(from, MSGS.size()));
        }
    }

    public static void clear() {
        synchronized (MSGS) { MSGS.clear(); RESTORED.clear(); dirty = true; }
    }

    public static void test() {
        push(1, "Notch_Fan", "this auction is insane", 0xFFFF8C42);
        push(2, "Sam", "hello from youtube!", COLORS[2]);
        push(0, "chimi_viewer", "first time here, love the stream", COLORS[0]);
    }

    /** Removes what the game font can't draw (emoji, control characters) and shortens long text. */
    static String clean(String s, int max) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder();
        boolean space = false;
        for (int k = 0; k < s.length(); ) {
            int cp = s.codePointAt(k);
            k += Character.charCount(cp);
            if (cp >= 0x1F000 || cp == 0xFE0F || cp == 0x200D) continue; // emoji and joiners show as boxes in the game font
            if (Character.isWhitespace(cp) || cp == 0x200B || cp == 0x00A0) { space = b.length() > 0; continue; }
            if (cp < 32 || cp == 127 || (cp >= 0x80 && cp < 0xA0)) continue;
            if (space) { b.append(' '); space = false; }
            b.appendCodePoint(cp);
        }
        String out = b.toString();
        return out.length() > max ? out.substring(0, Math.max(0, max - 2)) + ".." : out;
    }

    /** Lifts very dark name colours so they can be read on the dark chat background. */
    static int readable(int argb) {
        int r = (argb >> 16) & 255, g = (argb >> 8) & 255, b = argb & 255;
        double lum = 0.299 * r + 0.587 * g + 0.114 * b;
        if (lum < 110) {
            double t = (110 - lum) / 110 * 0.75 + 0.15;
            r += (int) ((255 - r) * t);
            g += (int) ((255 - g) * t);
            b += (int) ((255 - b) * t);
        }
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    // ---------- connections ----------
    public static int state(int p) { return SRC[p].state; }
    public static String status(int p) { return SRC[p].status; }
    public static boolean active(int p) { return SRC[p].state == CONNECTING || SRC[p].state == CONNECTED; }
    public static void connect(int p, String input) { SRC[p].connect(input); }
    public static void disconnect(int p) { SRC[p].stop(); }
    public static void toggle(int p, String input) { if (active(p)) disconnect(p); else connect(p, input); }
    public static void disconnectAll() { for (Source s : SRC) s.stop(); }

    /** One platform's connection. run() works until the connection is closed or stopped; it must keep checking alive(g). */
    public abstract static class Source {
        final int idx;
        public volatile int state = IDLE;
        public volatile String status = "Not connected";
        volatile boolean wanted;
        volatile int gen;
        private Thread thread;

        Source(int idx) { this.idx = idx; }

        final boolean alive(int g) { return wanted && gen == g; }

        /** Updates the shown state, unless this connection has already been replaced or stopped. */
        final void set(int g, int st, String msg) {
            if (gen == g) { state = st; status = msg; }
        }

        abstract void run(String input, int g) throws Exception;

        /** Closes sockets / processes so a blocked read ends. */
        void closeNow() {}

        final synchronized void connect(String input) {
            stop();
            final int g = ++gen;
            wanted = true;
            state = CONNECTING;
            status = "Connecting...";
            final Thread[] me = new Thread[1];
            me[0] = new Thread(() -> {
                try {
                    run(input, g);
                } catch (InterruptedException ignored) {
                    // stopped
                } catch (Throwable t) {
                    if (alive(g)) set(g, ERROR, "Error: " + brief(t));
                } finally {
                    synchronized (Source.this) {
                        if (gen == g) {
                            wanted = false;
                            if (state == CONNECTING || state == CONNECTED) { state = IDLE; status = "Disconnected"; }
                        }
                    }
                }
            }, "chimi-live-" + NAMES[idx]);
            me[0].setDaemon(true);
            thread = me[0];
            me[0].start();
        }

        final synchronized void stop() {
            wanted = false;
            gen++;
            try { closeNow(); } catch (Exception ignored) { /* already closed */ }
            if (thread != null) { thread.interrupt(); thread = null; }
            state = IDLE;
            status = "Not connected";
        }

        final void say(String user, String text, int color) { push(idx, user, text, color); }
    }

    static String brief(Throwable t) {
        String m = t.getMessage();
        if (m == null || m.isBlank()) m = t.getClass().getSimpleName();
        return m.length() > 80 ? m.substring(0, 80) : m;
    }
}
