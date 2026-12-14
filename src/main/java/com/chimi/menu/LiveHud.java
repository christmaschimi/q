package com.chimi.menu;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.ArrayList;
import java.util.List;

/** The on-screen box that shows TikTok / Twitch / YouTube chat. Move and resize it in Edit HUD positions ("Chat"). */
public final class LiveHud {
    private LiveHud() {}

    public static final int LINE = 10, PAD = 4, MAX_PER_MESSAGE = 3;
    public static final int HUD_ID = 4;

    /** One row on screen. continuation rows have no badge / name and are indented. */
    private record Row(int platform, String name, int nameColor, String text, boolean first, float alpha) {}

    private static final String[] SAMPLE_USERS = {"Chimi_Fan", "Sam", "tiktok_viewer", "Alex_YT", "mod_lena", "Ray"};
    private static final String[] SAMPLE_TEXT = {"this auction is insane", "hello from the stream!", "first time here, love it",
            "what is the starting bid?", "GG", "that item is so rare, I can't believe it"};

    public static int boxHeight() {
        return Math.max(1, Config.I.liveLines) * LINE + 4;
    }

    private static int withAlpha(int argb, float a) {
        int na = Math.round(((argb >>> 24) & 255) * Math.max(0f, Math.min(1f, a)));
        return (na << 24) | (argb & 0xFFFFFF);
    }

    private static String prefix(LiveChat.Msg m) {
        return "[" + LiveChat.TAGS[m.platform()] + "] " + m.user() + ": ";
    }

    /** Wraps the newest messages into at most maxLines rows (oldest first). */
    private static List<Row> layout(Minecraft mc, List<LiveChat.Msg> msgs, long now, int width, int maxLines, int fadeSec) {
        List<Row> rows = new ArrayList<>();
        int inner = width - PAD * 2;
        for (int i = msgs.size() - 1; i >= 0 && rows.size() < maxLines; i--) {
            LiveChat.Msg m = msgs.get(i);
            float alpha = 1f;
            if (fadeSec > 0) {
                double age = (now - m.time()) / 1000.0;
                if (age >= fadeSec) break; // older messages are older still
                if (age > fadeSec - 2) alpha = (float) ((fadeSec - age) / 2.0);
            }
            int pw = HudText.width(mc, prefix(m));
            List<String> parts = Wrap.wrap(m.text(), inner - pw, inner - 6, MAX_PER_MESSAGE, s -> HudText.width(mc, s));
            if (rows.size() + parts.size() > maxLines && !rows.isEmpty()) break;
            List<Row> mine = new ArrayList<>();
            for (int k = 0; k < parts.size(); k++) {
                mine.add(new Row(m.platform(), m.user(), m.color(), parts.get(k), k == 0, alpha));
            }
            // rows are collected newest first, so each message's rows go in reverse
            for (int k = mine.size() - 1; k >= 0; k--) rows.add(mine.get(k));
        }
        java.util.Collections.reverse(rows);
        while (rows.size() > maxLines) rows.remove(0);
        return rows;
    }

    private static void drawRows(GuiGraphicsExtractor g, Minecraft mc, int x, int y, int width, List<Row> rows) {
        if (rows.isEmpty()) return;
        HudShape.fill(g, x, y, width, rows.size() * LINE + 4, 0x88000000);
        int ty = y + 2;
        for (Row r : rows) {
            float a = r.alpha();
            int tx = x + PAD;
            if (r.first()) {
                String badge = "[" + LiveChat.TAGS[r.platform()] + "] ";
                HudText.draw(g, mc, badge, tx, ty, withAlpha(LiveChat.COLORS[r.platform()], a));
                tx += HudText.width(mc, badge);
                String nm = r.name() + ": ";
                HudText.draw(g, mc, nm, tx, ty, withAlpha(r.nameColor(), a));
                tx += HudText.width(mc, nm);
            } else {
                tx += 6;
            }
            HudText.draw(g, mc, r.text(), tx, ty, withAlpha(0xFFFFFFFF, a));
            ty += LINE;
        }
    }

    /** Draws the chat in the game (a HUD element). */
    public static void draw(GuiGraphicsExtractor g, DeltaTracker delta) {
        Config c = Config.I;
        if (!c.liveHud) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        int lines = Math.max(1, c.liveLines);
        List<Row> rows = layout(mc, LiveChat.recent(40), System.currentTimeMillis(), c.liveWidth, lines, c.liveFade);
        if (rows.isEmpty()) return;
        float sc = HudLayout.scale(HUD_ID);
        int[] pos = HudLayout.pos(HUD_ID, c.liveWidth, boxHeight(), false);
        int x = Math.round(pos[0] / sc), y = Math.round(pos[1] / sc);
        g.pose().pushMatrix();
        g.pose().scale(sc, sc);
        drawRows(g, mc, x, y, c.liveWidth, rows);
        g.pose().popMatrix();
    }

    /** Sample chat for the HUD editor and the menu preview: fills the box with made-up messages. */
    public static void drawPreview(GuiGraphicsExtractor g, Minecraft mc, int x, int y) {
        Config c = Config.I;
        long now = System.currentTimeMillis();
        List<LiveChat.Msg> sample = new ArrayList<>();
        for (int i = 0; i < SAMPLE_USERS.length; i++) {
            int p = i % 3 == 0 ? 1 : i % 3 == 1 ? 2 : 0;
            sample.add(new LiveChat.Msg(p, SAMPLE_USERS[i], SAMPLE_TEXT[i], p == 1 ? 0xFFFF8C42 : LiveChat.COLORS[p], now));
        }
        List<Row> rows = layout(mc, sample, now, c.liveWidth, Math.max(1, c.liveLines), 0);
        drawRows(g, mc, x, y, c.liveWidth, rows);
    }
}
