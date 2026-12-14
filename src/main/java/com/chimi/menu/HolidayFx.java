package com.chimi.menu;

import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * Animated holiday scenes for the HUD themes (Customize > HUD theme > Holiday).
 * Everything is drawn with plain fills and has no state: each particle's position is worked out from the clock, so
 * nothing needs a tick and nothing can leak. HudShape calls {@link #hud} behind the text of every HUD box, and
 * ChimiScreen calls {@link #menu} behind the menu text.
 */
public final class HolidayFx {
    private HolidayFx() {}

    public static final String[] NAMES = {
            "Thanksgiving", "Christmas", "Halloween", "Valentines", "New Years", "Easter", "4th of July", "St Patricks"};

    private static final long START = System.currentTimeMillis();

    public static int scene(String theme) {
        for (int i = 0; i < NAMES.length; i++) if (NAMES[i].equals(theme)) return i;
        return -1;
    }

    public static boolean isHoliday(String theme) { return scene(theme) >= 0; }

    /** Scene behind a HUD box. Tiny boxes (single keys) are skipped. */
    public static void hud(GuiGraphicsExtractor g, int x, int y, int w, int h) {
        if (w < 36 || h < 12) return;
        run(g, x + 1, y + 1, w - 2, h - 2, 0.8f);
    }

    /** Scene behind the whole menu panel (softer, because it also sits over the cards). */
    public static void menu(GuiGraphicsExtractor g, int x, int y, int w, int h) {
        run(g, x, y, w, h, 0.6f);
    }

    private static void run(GuiGraphicsExtractor g, int x, int y, int w, int h, float alpha) {
        if (!Config.I.themeFx) return;
        int sc = scene(Config.I.theme);
        if (sc < 0) return;
        Ctx c = new Ctx(g, x, y, w, h, alpha);
        switch (sc) {
            case 0 -> thanksgiving(c);
            case 1 -> christmas(c);
            case 2 -> halloween(c);
            case 3 -> valentines(c);
            case 4 -> newYears(c);
            case 5 -> easter(c);
            case 6 -> july(c);
            default -> stPatricks(c);
        }
    }

    // ------------------------------------------------------------------ helpers

    private static double frac(double v) { return v - Math.floor(v); }

    /** Stable pseudo-random number in [0,1) for particle i and a "which property" salt. */
    private static double rnd(int i, int salt) {
        int h = i * 0x9E3779B1 + salt * 0x85EBCA6B + 0x165667B1;
        h ^= h >>> 15; h *= 0x2C1B3C6D; h ^= h >>> 12; h *= 0x297A2D39; h ^= h >>> 15;
        return (h & 0xFFFFFF) / 16777216.0;
    }

    private static final class Ctx {
        final GuiGraphicsExtractor g;
        final int x, y, w, h;
        final float alpha;
        final double t;
        final int s;          // sprite scale: 2 on big areas (the menu), 1 on HUDs
        final boolean big;    // roomy enough for sprites such as turkeys and ghosts

        Ctx(GuiGraphicsExtractor g, int x, int y, int w, int h, float alpha) {
            this.g = g; this.x = x; this.y = y; this.w = w; this.h = h; this.alpha = alpha;
            this.t = (System.currentTimeMillis() - START) / 1000.0;
            this.s = w * h > 20000 ? 2 : 1;
            this.big = h >= 30 && w >= 60;
        }

        int count(double per10k, int min, int max) {
            int n = (int) Math.round(w * (double) h * per10k / 10000.0);
            return Math.max(min, Math.min(max, n));
        }

        /** Filled rectangle in local coordinates, clipped to the area. */
        void px(int lx, int ly, int pw, int ph, int rgb, double a) {
            int x0 = Math.max(lx, 0), y0 = Math.max(ly, 0), x1 = Math.min(lx + pw, w), y1 = Math.min(ly + ph, h);
            if (x1 <= x0 || y1 <= y0) return;
            int al = (int) Math.round(255 * Math.max(0, Math.min(1, a * alpha)));
            if (al <= 0) return;
            g.fill(x + x0, y + y0, x + x1, y + y1, (al << 24) | (rgb & 0xFFFFFF));
        }

        /** Rectangle in sprite units (multiplied by sc, offset from lx/ly). */
        void u(int lx, int ly, int sc, int ux, int uy, int uw, int uh, int rgb, double a) {
            px(lx + ux * sc, ly + uy * sc, uw * sc, uh * sc, rgb, a);
        }

        /** Draws a character-grid sprite; consecutive equal characters become one fill. */
        void sprite(String[] rows, String keys, int[] cols, int lx, int ly, int sc, double a) {
            for (int r = 0; r < rows.length; r++) {
                String row = rows[r];
                int i = 0;
                while (i < row.length()) {
                    char ch = row.charAt(i);
                    int j = i;
                    while (j < row.length() && row.charAt(j) == ch) j++;
                    int k = keys.indexOf(ch);
                    if (k >= 0) px(lx + i * sc, ly + r * sc, (j - i) * sc, sc, cols[k], a);
                    i = j;
                }
            }
        }

        /** Position along a looping path of length len for particle i moving at speed px/s. */
        double loop(int i, double speed, double len) { return frac(rnd(i, 3) + t * speed / len) * len; }

        double sway(int i, double amp) {
            return Math.sin(t * (1.0 + 1.4 * rnd(i, 5)) + rnd(i, 6) * 6.283) * amp;
        }
    }

    // ------------------------------------------------------------------ shared pieces

    private static void sparkles(Ctx c, int[] pal, double per10k, int salt) {
        int n = c.count(per10k, 2, 18);
        for (int i = salt; i < salt + n; i++) {
            int sx = (int) (rnd(i, 1) * c.w), sy = (int) (rnd(i, 2) * c.h);
            double tw = Math.max(0, Math.sin(c.t * 1.8 + rnd(i, 3) * 6.283));
            tw = tw * tw * tw;
            if (tw < 0.05) continue;
            int col = pal[(int) (rnd(i, 4) * pal.length)];
            c.px(sx + 1, sy, 1, 3, col, tw);
            c.px(sx, sy + 1, 3, 1, col, tw);
        }
    }

    private static void confetti(Ctx c, int[] pal, double per10k) {
        int n = c.count(per10k, 2, 32);
        for (int i = 600; i < 600 + n; i++) {
            double yy = c.loop(i, 12 + 14 * rnd(i, 2), c.h + 6) - 3;
            double xx = rnd(i, 1) * c.w + c.sway(i, 4);
            boolean flat = Math.sin(c.t * 6 + rnd(i, 7) * 6.283) > 0;
            int col = pal[(int) (rnd(i, 9) * pal.length)];
            c.px((int) xx, (int) yy, flat ? 3 : 1, flat ? 1 : 3, col, 0.9);
        }
    }

    private static void fireworks(Ctx c, int[] pal, int count) {
        for (int i = 0; i < count; i++) {
            double period = 2.6 + 1.8 * rnd(i, 1);
            double tt = c.t + rnd(i, 2) * period;
            int k = (int) Math.floor(tt / period);
            double p = tt / period - k;
            int seed = i * 977 + k * 31;
            double fx = c.w * (0.18 + 0.64 * rnd(seed, 3)), fy = c.h * (0.2 + 0.4 * rnd(seed, 4));
            int col = pal[(int) (rnd(seed, 5) * pal.length)];
            if (p < 0.18) {
                double q = p / 0.18;
                double ry = c.h - (c.h - fy) * q * (2 - q);
                c.px((int) fx, (int) ry, 1, 2, 0xFFFFFF, 0.9);
                c.px((int) fx, (int) ry + 3, 1, 1, col, 0.5);
            } else {
                double q = (p - 0.18) / 0.82;
                double maxR = Math.max(5, Math.min(34, Math.min(c.w, c.h) * 0.4));
                double r = maxR * (1 - (1 - q) * (1 - q));
                double a = Math.pow(1 - q, 1.3);
                int ns = c.big ? 16 : 10, sz = (c.big && q < 0.5) ? 2 : 1;
                double rot = rnd(seed, 6) * 0.5;
                for (int j = 0; j < ns; j++) {
                    double ang = Math.PI * 2 * j / ns + rot;
                    int sx = (int) (fx + Math.cos(ang) * r);
                    int sy = (int) (fy + Math.sin(ang) * r + q * q * maxR * 0.5);
                    c.px(sx, sy, sz, sz, col, a);
                }
            }
        }
    }

    // ------------------------------------------------------------------ Thanksgiving

    private static final int[] LEAF = {0xE8731A, 0xC0392B, 0xF2B01E, 0x8B4A1F, 0xD35400, 0xA93226};
    private static final int[] FAN = {0xC0392B, 0xE8731A, 0xF2B01E, 0xE8731A, 0xC0392B};
    private static final int[][] FAN_BARS = {{1, 5, 4}, {2, 3, 6}, {3, 1, 8}, {4, 0, 9}, {5, 0, 5}, {6, 1, 3}, {7, 2, 2}};

    private static void thanksgiving(Ctx c) {
        int u = c.s;
        int n = c.count(7, 3, 46);
        for (int i = 0; i < n; i++) {
            double yy = c.loop(i, 14 + 16 * rnd(i, 2), c.h + 12 * u) - 6 * u;
            double xx = rnd(i, 1) * c.w + c.sway(i, 5 + 7 * rnd(i, 6));
            boolean wide = frac(c.t * (1.5 + 1.5 * rnd(i, 7)) + rnd(i, 8)) < 0.5;
            int col = LEAF[(int) (rnd(i, 9) * LEAF.length)];
            int lx = (int) xx, ly = (int) yy;
            if (wide) {
                c.px(lx + u, ly, 2 * u, u, col, 0.95);
                c.px(lx, ly + u, 4 * u, u, col, 0.95);
                c.px(lx + u, ly + 2 * u, 2 * u, u, col, 0.95);
            } else {
                c.px(lx + u, ly, 2 * u, 4 * u, col, 0.95);
                c.px(lx, ly + u, u, 2 * u, col, 0.8);
            }
        }
        if (c.big && c.h >= 40) {
            int nt = Math.max(1, Math.min(3, c.w / 200));
            for (int i = 0; i < nt; i++) {
                int lx = (int) (c.loop(i + 100, 9 + 5 * rnd(i, 2), c.w + 20 * u) - 14 * u);
                int frame = ((int) (c.t * 5 + i)) & 1;
                turkey(c, lx, c.h - 12 * u - 1 - frame, u, frame);
            }
        }
    }

    /** A turkey walking to the right, 14 x 12 sprite units. */
    private static void turkey(Ctx c, int lx, int ly, int sc, int frame) {
        for (int k = 0; k < FAN_BARS.length; k++) {
            int[] b = FAN_BARS[k];
            c.u(lx, ly, sc, b[0], b[1], 1, b[2], FAN[k % FAN.length], 0.95);
        }
        c.u(lx, ly, sc, 5, 5, 6, 4, 0x7A4B24, 0.95);   // body
        c.u(lx, ly, sc, 6, 4, 4, 1, 0x7A4B24, 0.95);
        c.u(lx, ly, sc, 6, 9, 4, 1, 0x7A4B24, 0.95);
        c.u(lx, ly, sc, 6, 6, 3, 2, 0xA0652F, 0.95);   // wing
        c.u(lx, ly, sc, 10, 3, 2, 3, 0x7A4B24, 0.95);  // neck
        c.u(lx, ly, sc, 11, 2, 2, 2, 0x8C5A2E, 0.95);  // head
        c.u(lx, ly, sc, 12, 2, 1, 1, 0x111111, 1.0);   // eye
        c.u(lx, ly, sc, 13, 3, 1, 1, 0xF2C94C, 1.0);   // beak
        c.u(lx, ly, sc, 12, 4, 1, 2, 0xD62828, 1.0);   // wattle
        int a = frame == 0 ? 6 : 7, b = frame == 0 ? 9 : 8;
        c.u(lx, ly, sc, a, 10, 1, 2, 0xE0A030, 0.95);  // legs
        c.u(lx, ly, sc, b, 10, 1, 2, 0xE0A030, 0.95);
    }

    // ------------------------------------------------------------------ Christmas

    private static final int[] BULBS = {0xFF3B30, 0x34C759, 0xFFD60A, 0x0A84FF};
    private static final int[] ORNAMENT = {0xE01E4F, 0x2E86DE, 0x27AE60, 0xFFD60A, 0xC56CF0};
    private static final String[] BAUBLE = {".YY.", "XXXX", "XhXX", "XXXX", ".XX."};

    private static void christmas(Ctx c) {
        int n1 = c.count(9, 4, 70);
        for (int i = 0; i < n1; i++) {
            double yy = c.loop(i, 8 + 8 * rnd(i, 2), c.h + 4) - 2;
            double xx = rnd(i, 1) * c.w + Math.sin(c.t * 0.9 + rnd(i, 3) * 6.283) * 3;
            c.px((int) xx, (int) yy, 1, 1, 0xFFFFFF, 0.55);
        }
        int n2 = c.count(4, 2, 30);
        for (int i = 500; i < 500 + n2; i++) {
            double yy = c.loop(i, 18 + 12 * rnd(i, 2), c.h + 8) - 4;
            double xx = rnd(i, 1) * c.w + c.sway(i, 5);
            if (c.w * c.h > 4000) {
                c.px((int) xx + 1, (int) yy, 1, 3, 0xFFFFFF, 0.95);
                c.px((int) xx, (int) yy + 1, 3, 1, 0xFFFFFF, 0.95);
            } else {
                c.px((int) xx, (int) yy, 2, 2, 0xFFFFFF, 0.9);
            }
        }
        if (c.h >= 20) {
            c.px(0, 0, c.w, 1, 0x1E6B34, 0.8);
            int idx = 0;
            for (int x = 5; x < c.w - 3; x += 9, idx++) {
                int d = (int) Math.round(2 * Math.sin(Math.PI * (idx % 4) / 3.0));
                double tw = 0.5 + 0.5 * (0.5 + 0.5 * Math.sin(c.t * 2.8 + idx * 1.9));
                if (d > 0) c.px(x, 1, 1, d, 0x1E6B34, 0.8);
                c.px(x, 1 + d, 2, 1, 0x1E6B34, 0.9);
                c.px(x, 2 + d, 2, 3, BULBS[idx % BULBS.length], tw);
            }
        }
        if (c.big) {
            int n3 = c.count(0.4, 1, 6);
            for (int i = 800; i < 800 + n3; i++) {
                double yy = c.loop(i, 9 + 6 * rnd(i, 2), c.h + 12 * c.s) - 6 * c.s;
                double xx = rnd(i, 1) * c.w + c.sway(i, 6);
                int col = ORNAMENT[(int) (rnd(i, 9) * ORNAMENT.length)];
                c.sprite(BAUBLE, "YXh", new int[]{0xFFD60A, col, 0xFFFFFF}, (int) xx, (int) yy, c.s, 0.9);
            }
        }
    }

    // ------------------------------------------------------------------ Halloween

    private static final String[] BAT_UP = {"X...X...X", "XX.XXX.XX", "XXXXXXXXX", ".X.XXX.X.", "....X...."};
    private static final String[] BAT_DN = {"....X....", ".X.XXX.X.", "XXXXXXXXX", "XX.XXX.XX", "X...X...X"};
    private static final String[] MINI_UP = {"X...X", "XX.XX", ".XXX."};
    private static final String[] MINI_DN = {".XXX.", "XX.XX", "X...X"};
    private static final String[] GHOST = {".XXXXX.", "XXXXXXX", "XeXXXeX", "XXXXXXX", "XXXXXXX", "XXXXXXX", "XX.X.XX"};
    private static final String[] PUMPKIN = {"...gg...", ".oooooo.", "oooooooo", "ooKooKoo", "oooooooo", "ooKKKKoo", ".oooooo."};

    private static void halloween(Ctx c) {
        int nb = c.big ? c.count(0.3, 1, 5) : Math.max(1, Math.min(3, c.w / 60));
        for (int i = 0; i < nb; i++) {
            boolean right = rnd(i, 10) < 0.5;
            double p = c.loop(i + 10, 20 + 16 * rnd(i, 2), c.w + 24) - 12;
            int bx = right ? (int) p : c.w - 9 - (int) p;
            int by = (int) (c.h * (0.1 + 0.5 * rnd(i, 4)) + Math.sin(c.t * 2.2 + rnd(i, 3) * 6.283) * c.h * 0.08);
            boolean up = (((int) (c.t * 7 + rnd(i, 5) * 4)) & 1) == 0;
            if (c.big) c.sprite(up ? BAT_UP : BAT_DN, "X", new int[]{0x7E57C2}, bx, by, 1, 0.95);
            else c.sprite(up ? MINI_UP : MINI_DN, "X", new int[]{0x7E57C2}, bx, by, 1, 0.95);
        }
        int ne = c.count(5, 3, 40);
        for (int i = 200; i < 200 + ne; i++) {
            double yy = c.h + 3 - c.loop(i, 6 + 8 * rnd(i, 2), c.h + 6);
            double xx = rnd(i, 1) * c.w + c.sway(i, 3);
            double fl = 0.5 + 0.4 * Math.sin(c.t * 5 + rnd(i, 7) * 6.283);
            c.px((int) xx, (int) yy, 1, 1, rnd(i, 9) < 0.6 ? 0xFF8A1F : 0xB36BFF, fl);
        }
        if (c.big && c.h >= 40) {
            int u = c.s;
            int ng = c.count(0.15, 1, 3);
            for (int i = 300; i < 300 + ng; i++) {
                int gx = (int) (c.loop(i, 5 + 4 * rnd(i, 2), c.w + 16 * u) - 8 * u);
                int gy = (int) (c.h * (0.12 + 0.3 * rnd(i, 4)) + Math.sin(c.t * 1.3 + rnd(i, 3) * 6.283) * 3);
                c.sprite(GHOST, "Xe", new int[]{0xF2F2FF, 0x2A2A44}, gx, gy, u, 0.55);
            }
            int np = c.count(0.12, 1, 4);
            for (int i = 0; i < np; i++) {
                int pxl = (int) ((i + 0.5) / np * c.w - 4 * u);
                boolean on = Math.sin(c.t * 6 + i * 2) > 0;
                c.sprite(PUMPKIN, "goK", new int[]{0x3A7D2C, 0xE8731A, on ? 0xFFE066 : 0xF2B01E}, pxl, c.h - 7 * u - 1, u, 0.9);
            }
        }
    }

    // ------------------------------------------------------------------ Valentines

    private static final int[] HEART = {0xFF4D88, 0xE01E4F, 0xFF8FB8, 0xFFFFFF, 0xFF2E63};
    private static final String[] HEART_S = {".X.X.", "XXXXX", ".XXX.", "..X.."};
    private static final String[] HEART_L = {".XX.XX.", "XXXXXXX", "XXXXXXX", ".XXXXX.", "..XXX..", "...X..."};

    private static void valentines(Ctx c) {
        int n = c.count(3.5, 2, 28);
        for (int i = 0; i < n; i++) {
            boolean large = c.w * c.h > 8000 && rnd(i, 4) < 0.3;
            double yy = c.h + 8 - c.loop(i, 9 + 13 * rnd(i, 2), c.h + 16);
            double xx = rnd(i, 1) * c.w + c.sway(i, 6);
            int col = HEART[(int) (rnd(i, 9) * HEART.length)];
            c.sprite(large ? HEART_L : HEART_S, "X", new int[]{col}, (int) xx, (int) yy, 1, 0.85);
        }
        sparkles(c, new int[]{0xFFFFFF, 0xFFB3D1}, 2.5, 400);
    }

    // ------------------------------------------------------------------ New Year's

    private static final int[] PARTY = {0xFFD84D, 0xFF4D6D, 0x4DD2FF, 0x7CFF6B, 0xE879F9, 0xFFFFFF};

    private static void newYears(Ctx c) {
        fireworks(c, PARTY, c.count(0.22, 1, 5));
        confetti(c, PARTY, 3);
        sparkles(c, new int[]{0xFFD84D, 0xFFFFFF}, 1.5, 450);
    }

    // ------------------------------------------------------------------ Easter

    private static final int[] PETAL = {0xFFB3D9, 0xFFFFFF, 0xC7A6FF, 0xB8F2E6, 0xFFF3A0};
    private static final int[][] EGG = {{0xFF9EC8, 0xFFFFFF}, {0x9ED8FF, 0xFFF3A0}, {0xB7F0C0, 0xFF9EC8}, {0xE0B8FF, 0xFFFFFF}, {0xFFE08A, 0x9ED8FF}};
    private static final String[] EGG_S = {".X.", "XXX", "SSS", ".X."};
    private static final String[] EGG_L = {".XXX.", "XXXXX", "SSSSS", "XXXXX", "XSXSX", ".XXX."};
    private static final String[] BUNNY = {
            ".XX...XX.", ".XP...PX.", ".XP...PX.", ".XXXXXXX.", "XXXXXXXXX", "XXeXXXeXX",
            "XXXXNXXXX", ".XXXXXXX.", "XXXXXXXXX", "XXXXXXXXX", ".XX...XX."};

    private static void easter(Ctx c) {
        int n = c.count(4, 3, 34);
        for (int i = 0; i < n; i++) {
            double yy = c.loop(i, 10 + 10 * rnd(i, 2), c.h + 6) - 3;
            double xx = rnd(i, 1) * c.w + c.sway(i, 6);
            c.px((int) xx, (int) yy, 2, 2, PETAL[(int) (rnd(i, 9) * PETAL.length)], 0.9);
        }
        int ne = c.count(0.9, 1, 8);
        for (int i = 900; i < 900 + ne; i++) {
            boolean large = c.big;
            int eh = large ? 6 : 4;
            double yy = c.loop(i, 8 + 6 * rnd(i, 2), c.h + 2 * eh) - eh;
            double xx = rnd(i, 1) * c.w + c.sway(i, 3);
            int[] pair = EGG[(int) (rnd(i, 9) * EGG.length)];
            c.sprite(large ? EGG_L : EGG_S, "XS", pair, (int) xx, (int) yy, 1, 0.95);
        }
        if (c.big && c.h >= 40) {
            int u = c.s;
            int bx = (int) (c.loop(700, 12, c.w + 30 * u) - 15 * u);
            int hop = (int) (Math.abs(Math.sin(c.t * 3.3)) * 6 * u);
            c.sprite(BUNNY, "XPeN", new int[]{0xF5F0F0, 0xFFB3C6, 0x222222, 0xFF8FA3}, bx, c.h - 11 * u - 1 - hop, u, 0.95);
        }
    }

    // ------------------------------------------------------------------ 4th of July

    private static final int[] RWB = {0xFF3B3B, 0xFFFFFF, 0x4D7CFF};

    private static void july(Ctx c) {
        fireworks(c, RWB, c.count(0.2, 1, 4));
        confetti(c, RWB, 3);
        sparkles(c, new int[]{0xFFFFFF, 0x9DB8FF}, 2.5, 460);
    }

    // ------------------------------------------------------------------ St Patrick's Day

    private static final int[] GREEN = {0x2ECC71, 0x27AE60, 0x58D68D, 0x1E8449};
    private static final String[] CLOVER_S = {".X.X.", "XXXXX", ".XXX.", "..S..", "..S.."};
    private static final String[] CLOVER_L = {".XX.XX.", "XXXXXXX", ".XXXXX.", "..XXX..", "...X...", "...S...", "..S...."};
    private static final int[] COIN_W = {3, 2, 1, 2};

    private static void stPatricks(Ctx c) {
        int n = c.count(2.4, 2, 22);
        for (int i = 0; i < n; i++) {
            boolean large = c.w * c.h > 8000 && rnd(i, 4) < 0.4;
            double yy = c.loop(i, 11 + 11 * rnd(i, 2), c.h + 14) - 7;
            double xx = rnd(i, 1) * c.w + c.sway(i, 6);
            int col = GREEN[(int) (rnd(i, 9) * GREEN.length)];
            c.sprite(large ? CLOVER_L : CLOVER_S, "XS", new int[]{col, 0x1E8449}, (int) xx, (int) yy, 1, 0.9);
        }
        int nc = c.count(1.5, 1, 12);
        for (int i = 950; i < 950 + nc; i++) {
            double yy = c.loop(i, 14 + 12 * rnd(i, 2), c.h + 8) - 4;
            double xx = rnd(i, 1) * c.w + c.sway(i, 4);
            int cw = COIN_W[(int) (frac(c.t * 1.6 + rnd(i, 7)) * 4) & 3];
            c.px((int) xx + (3 - cw) / 2, (int) yy, cw, 3, 0xF2C94C, 0.95);
            if (cw == 3) c.px((int) xx, (int) yy, 1, 1, 0xFFF3B0, 0.95);
        }
        sparkles(c, new int[]{0xF2C94C, 0xFFFFFF}, 1.5, 480);
    }
}
