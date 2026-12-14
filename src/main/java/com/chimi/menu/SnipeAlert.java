package com.chimi.menu;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;

/**
 * "SNIPE NOW": for the last 10 seconds of an auction the screen edges pulse red, a big SNIPE NOW banner flashes with the
 * seconds left, and an emergency siren plays (assets/chimismenu/sounds/snipe_alarm.ogg, 10 seconds long, so it ends with the auction).
 * The siren follows the Sounds switch in the Auction menu; the red flash and banner always show.
 */
public final class SnipeAlert {
    private SnipeAlert() {}

    private static final SoundEvent EVENT =
            SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath(ChimiMenuClient.ID, "snipe_alarm"));
    private static final int WINDOW = 10;

    private static SimpleSoundInstance playing;
    private static long testUntil;

    /** Menu "Test snipe" button: shows the alert for 6 seconds. */
    public static void test() { testUntil = System.currentTimeMillis() + 6000; }

    private static boolean testing() { return System.currentTimeMillis() < testUntil; }

    /** Seconds left while the alert is on, or -1 when it isn't. */
    public static int secondsLeft() {
        var a = ChimiMenuClient.auction;
        if (a != null && !a.isOver() && a.secondsLeft() <= WINDOW && a.secondsLeft() > 0) return (int) a.secondsLeft();
        if (testing()) return (int) Math.max(1, (testUntil - System.currentTimeMillis()) / 1000 + 1);
        return -1;
    }

    public static boolean active() { return secondsLeft() > 0; }

    /** Call every client tick: starts the siren when the alert begins and cuts it off when it ends. */
    public static void update() {
        Minecraft mc = Minecraft.getInstance();
        boolean want = active() && Config.I.aucSounds && !WinCelebration.active();
        if (want && playing == null) {
            playing = SimpleSoundInstance.forUI(EVENT, 1.0f, 0.25f) /* quarter volume */;
            mc.getSoundManager().play(playing);
        } else if (!want && playing != null) {
            stop();
        }
    }

    public static void stop() {
        if (playing != null) Minecraft.getInstance().getSoundManager().stop(playing);
        playing = null;
    }

    private static int argb(int rgb, float a) {
        return (Math.max(0, Math.min(255, Math.round(a * 255))) << 24) | (rgb & 0xFFFFFF);
    }

    public static void draw(GuiGraphicsExtractor g, DeltaTracker delta) {
        int secs = secondsLeft();
        if (secs <= 0 || WinCelebration.active()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;

        long now = System.currentTimeMillis();
        double t = now / 1000.0;
        float pulse = (float) (0.5 + 0.5 * Math.sin(t * Math.PI * 2 * 2.5)); // 2.5 flashes a second
        int W = mc.getWindow().getGuiScaledWidth(), H = mc.getWindow().getGuiScaledHeight();

        // red glow creeping in from every edge of the screen
        int bands = 16, thick = Math.max(2, Math.min(W, H) / 40);
        for (int i = 0; i < bands; i++) {
            float fall = 1f - i / (float) bands;
            int c = argb(0xFF1010, (0.16f + 0.42f * pulse) * fall * fall);
            int d0 = i * thick, d1 = d0 + thick;
            g.fill(0, d0, W, d1, c);
            g.fill(0, H - d1, W, H - d0, c);
            g.fill(0, d1, d0 + thick, H - d1, c);
            g.fill(W - d1, d1, W - d0, H - d1, c);
        }

        // SNIPE NOW banner with a little shake and a pop on every beat
        String title = "SNIPE NOW";
        float scale = 4f + 0.35f * pulse;
        int tw = HudText.width(mc, title);
        float bw = tw * scale + 26, bh = 8 * scale + 18;
        float cx = W / 2f + (float) Math.sin(t * 40) * 1.2f, cy = H * 0.26f;
        float x0 = cx - bw / 2, y0 = cy - bh / 2;
        g.fill(Math.round(x0 - 3), Math.round(y0 - 3), Math.round(x0 + bw + 3), Math.round(y0 + bh + 3), argb(0xFF3030, 0.35f + 0.35f * pulse));
        g.fill(Math.round(x0), Math.round(y0), Math.round(x0 + bw), Math.round(y0 + bh), argb(0xC01010, 0.92f));
        g.fill(Math.round(x0), Math.round(y0), Math.round(x0 + bw), Math.round(y0 + 3), 0xFFFF6A6A);
        g.fill(Math.round(x0), Math.round(y0 + bh - 3), Math.round(x0 + bw), Math.round(y0 + bh), 0xFF600808);
        g.pose().pushMatrix();
        g.pose().translate(cx - tw * scale / 2f, cy - 4 * scale);
        g.pose().scale(scale, scale);
        HudText.draw(g, mc, title, 1, 1, 0xFF400000);
        HudText.draw(g, mc, title, 0, 0, 0xFFFFFFFF);
        g.pose().popMatrix();

        // seconds left under the banner
        String left = secs + "s";
        float s2 = 3f;
        int lw = HudText.width(mc, left);
        g.pose().pushMatrix();
        g.pose().translate(cx - lw * s2 / 2f, y0 + bh + 8);
        g.pose().scale(s2, s2);
        HudText.draw(g, mc, left, 0, 0, pulse > 0.5f ? 0xFFFFFFFF : 0xFFFF6A6A);
        g.pose().popMatrix();
    }
}
