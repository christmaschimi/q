package com.chimi.menu;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.ArrayDeque;

/**
 * Keystrokes HUD: W / A S D, Shift, Ctrl, Space and LMB / RMB boxes that light up while you hold them.
 * The mouse boxes can also show your clicks per second (CPS).
 * Every key can be turned on or off on the Keys page; rows with nothing on disappear and the HUD shrinks.
 * Move and resize it with Keys > Edit HUD positions ("Keys").
 */
public final class Keystrokes {
    private Keystrokes() {}

    public static final String[] NAMES = {"W", "A", "S", "D", "Shift", "Ctrl", "Space", "LMB", "RMB", "CPS"};

    public static boolean isOn(int i) {
        Config c = Config.I;
        return switch (i) {
            case 0 -> c.ksW; case 1 -> c.ksA; case 2 -> c.ksS; case 3 -> c.ksD;
            case 4 -> c.ksShift; case 5 -> c.ksCtrl; case 6 -> c.ksSpace;
            case 7 -> c.ksLmb; case 8 -> c.ksRmb; default -> c.ksCps;
        };
    }

    public static void toggle(int i) {
        Config c = Config.I;
        switch (i) {
            case 0 -> c.ksW = !c.ksW; case 1 -> c.ksA = !c.ksA; case 2 -> c.ksS = !c.ksS; case 3 -> c.ksD = !c.ksD;
            case 4 -> c.ksShift = !c.ksShift; case 5 -> c.ksCtrl = !c.ksCtrl; case 6 -> c.ksSpace = !c.ksSpace;
            case 7 -> c.ksLmb = !c.ksLmb; case 8 -> c.ksRmb = !c.ksRmb; default -> c.ksCps = !c.ksCps;
        }
        Config.save();
    }

    private static final int KEY = 22, GAP = 2, SHIFT_H = 16, SPACE_H = 14, MOUSE_H = 26, MOUSE_H_SMALL = 16;
    public static final int WIDTH = 3 * KEY + 2 * GAP;

    private static boolean row2() { Config c = Config.I; return c.ksA || c.ksS || c.ksD; }
    private static boolean row3() { Config c = Config.I; return c.ksShift || c.ksCtrl; }
    private static boolean row5() { Config c = Config.I; return c.ksLmb || c.ksRmb; }
    private static int mouseH() { return Config.I.ksCps ? MOUSE_H : MOUSE_H_SMALL; }

    /** Height of the pad with the keys that are currently on (never 0, so it can still be found and moved in the editor). */
    public static int height() {
        Config c = Config.I;
        int h = 0, rows = 0;
        if (c.ksW) { h += KEY; rows++; }
        if (row2()) { h += KEY; rows++; }
        if (row3()) { h += SHIFT_H; rows++; }
        if (c.ksSpace) { h += SPACE_H; rows++; }
        if (row5()) { h += mouseH(); rows++; }
        if (rows == 0) return 14;
        return h + (rows - 1) * GAP;
    }

    // click tracking for CPS: times (ms) of recent presses, plus last seen button states
    private static final ArrayDeque<Long> leftClicks = new ArrayDeque<>(), rightClicks = new ArrayDeque<>();
    private static boolean lastLeft, lastRight;

    /** Watches the mouse buttons for new presses. Called every frame the HUD draws and every tick, so quick clicks aren't missed. */
    public static void update(Minecraft mc) {
        boolean l = mc.mouseHandler.isLeftPressed(), r = mc.mouseHandler.isRightPressed();
        long now = System.currentTimeMillis();
        if (l && !lastLeft) leftClicks.addLast(now);
        if (r && !lastRight) rightClicks.addLast(now);
        lastLeft = l;
        lastRight = r;
        trim(leftClicks, now);
        trim(rightClicks, now);
    }

    private static void trim(ArrayDeque<Long> q, long now) {
        while (!q.isEmpty() && now - q.peekFirst() > 1000) q.pollFirst();
    }

    public static int leftCps() { trim(leftClicks, System.currentTimeMillis()); return leftClicks.size(); }
    public static int rightCps() { trim(rightClicks, System.currentTimeMillis()); return rightClicks.size(); }

    /** Draws the pad with its top-left at (x, y), in the current (already scaled) coordinates. live=false shows it idle (editor / menu sample). */
    public static void drawPad(GuiGraphicsExtractor g, Minecraft mc, int x, int y, boolean live) {
        Config c = Config.I;
        var o = mc.options;
        boolean cps = c.ksCps;
        int half = (WIDTH - GAP) / 2;
        int yy = y;

        if (c.ksW) {
            key(g, mc, "W", x + KEY + GAP, yy, KEY, KEY, live && o.keyUp.isDown(), null);
            yy += KEY + GAP;
        }
        if (row2()) {
            if (c.ksA) key(g, mc, "A", x, yy, KEY, KEY, live && o.keyLeft.isDown(), null);
            if (c.ksS) key(g, mc, "S", x + KEY + GAP, yy, KEY, KEY, live && o.keyDown.isDown(), null);
            if (c.ksD) key(g, mc, "D", x + 2 * (KEY + GAP), yy, KEY, KEY, live && o.keyRight.isDown(), null);
            yy += KEY + GAP;
        }
        if (row3()) {
            boolean sh = live && o.keyShift.isDown(), ctrl = live && o.keySprint.isDown();
            if (c.ksShift && c.ksCtrl) {
                key(g, mc, "Shift", x, yy, half, SHIFT_H, sh, null);
                key(g, mc, "Ctrl", x + half + GAP, yy, WIDTH - half - GAP, SHIFT_H, ctrl, null);
            } else if (c.ksShift) {
                key(g, mc, "Shift", x, yy, WIDTH, SHIFT_H, sh, null);
            } else {
                key(g, mc, "Ctrl", x, yy, WIDTH, SHIFT_H, ctrl, null);
            }
            yy += SHIFT_H + GAP;
        }
        if (c.ksSpace) {
            key(g, mc, "Space", x, yy, WIDTH, SPACE_H, live && o.keyJump.isDown(), null);
            yy += SPACE_H + GAP;
        }
        if (row5()) {
            int mh = mouseH();
            boolean l = live && mc.mouseHandler.isLeftPressed(), r = live && mc.mouseHandler.isRightPressed();
            String ls = cps ? (live ? leftCps() : 0) + " CPS" : null, rs = cps ? (live ? rightCps() : 0) + " CPS" : null;
            if (c.ksLmb && c.ksRmb) {
                key(g, mc, "LMB", x, yy, half, mh, l, ls);
                key(g, mc, "RMB", x + half + GAP, yy, WIDTH - half - GAP, mh, r, rs);
            } else if (c.ksLmb) {
                key(g, mc, "LMB", x, yy, WIDTH, mh, l, ls);
            } else {
                key(g, mc, "RMB", x, yy, WIDTH, mh, r, rs);
            }
        }
    }

    /** One box. With a sub label (the CPS line) the text is drawn in two rows. */
    private static void key(GuiGraphicsExtractor g, Minecraft mc, String label, int x, int y, int w, int h, boolean down, String sub) {
        int accent = Config.I.accent;
        HudShape.fill(g, x, y, w, h, down ? (0xE6000000 | (accent & 0xFFFFFF)) : 0x99000000);
        int main = down ? 0xFF101010 : 0xFFFFFFFF;
        int dim = down ? 0xFF303030 : 0xFFBBBBBB;
        int tw = HudText.width(mc, label);
        if (sub == null) {
            HudText.draw(g, mc, label, x + (w - tw) / 2, y + (h - 8) / 2, main);
        } else {
            HudText.draw(g, mc, label, x + (w - tw) / 2, y + 5, main);
            HudText.draw(g, mc, sub, x + (w - HudText.width(mc, sub)) / 2, y + 15, dim);
        }
    }

    public static void draw(GuiGraphicsExtractor g, DeltaTracker delta) {
        if (!Config.I.keysHud) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        update(mc);
        float sc = HudLayout.scale(3);
        int[] pos = HudLayout.pos(3, WIDTH, height(), false);
        int x = Math.round(pos[0] / sc), y = Math.round(pos[1] / sc);
        g.pose().pushMatrix();
        g.pose().scale(sc, sc);
        drawPad(g, mc, x, y, true);
        g.pose().popMatrix();
    }
}
