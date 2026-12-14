package com.chimi.menu;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Method;
import java.util.concurrent.ThreadLocalRandom;

/**
 * The auction item floating in front of you, spinning in real 3D, with a label above it (item, time left, top bid) and a puff of dust.
 * It is a client-only item entity (only you see it; it is never sent to the server and can't be picked up), so the game draws it
 * with its normal 3D item model and spin. Shows while an auction is waiting to start or running, and for a few seconds after you
 * pick an item in the Auction menu. "Show in world" in the Auction menu turns it off.
 * If the game won't take the entity, the old flat spinning picture is drawn instead (also what Config.aucHoloFlat forces).
 */
public final class AuctionHologram {
    private AuctionHologram() {}

    private static final long PREVIEW_MS = 6000;
    private static final int FAKE_ID = -418273;

    private static ItemStack previewStack = ItemStack.EMPTY;
    private static long previewUntil;

    private static ItemEntity entity;
    private static ItemStack entityStack = ItemStack.EMPTY;
    private static double ax, ay, az;
    private static boolean worldFailed;
    private static int tickN;

    // flat fallback state
    private static ItemStack shown = ItemStack.EMPTY;
    private static long shownSince;

    /** Called when an item is picked in the Auction menu. */
    public static void preview(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return;
        previewStack = stack.copy();
        previewUntil = System.currentTimeMillis() + PREVIEW_MS;
    }

    private static boolean live() {
        var a = ChimiMenuClient.auction;
        return (a != null && !a.isOver()) || ChimiMenuClient.auctionPending();
    }

    private static ItemStack wanted() {
        if (live() && !ChimiMenuClient.auctionStack.isEmpty()) return ChimiMenuClient.auctionStack;
        if (System.currentTimeMillis() < previewUntil) return previewStack;
        return ItemStack.EMPTY;
    }

    // ---------- the real 3D item ----------
    private static boolean tryCall(Object o, String name) {
        try {
            Method m = o.getClass().getMethod(name);
            m.invoke(o);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static boolean addToLevel(Object level, ItemEntity e) {
        for (String n : new String[]{"addEntity", "putNonPlayerEntity"}) {
            for (Method m : level.getClass().getMethods()) {
                if (!m.getName().equals(n)) continue;
                Class<?>[] p = m.getParameterTypes();
                try {
                    if (p.length == 1 && p[0].isAssignableFrom(ItemEntity.class)) { m.invoke(level, e); return true; }
                    if (p.length == 2 && p[0] == int.class && p[1].isAssignableFrom(ItemEntity.class)) { m.invoke(level, e.getId(), e); return true; }
                } catch (Exception ignored) {
                    // try the next candidate
                }
            }
        }
        return false;
    }

    /** Picks a spot about two blocks in front of you at chest height, closer if a wall is in the way. */
    private static boolean anchor(Minecraft mc) {
        Vec3 eye = mc.player.getEyePosition();
        Vec3 look = mc.player.getLookAngle();
        double hx = look.x, hz = look.z, hl = Math.sqrt(hx * hx + hz * hz);
        if (hl < 1e-4) { hx = 0; hz = 1; hl = 1; }
        hx /= hl; hz /= hl;
        for (double d = 2.4; d >= 0.9; d -= 0.3) {
            double x = eye.x + hx * d, y = eye.y - 0.75, z = eye.z + hz * d;
            if (mc.level.getBlockState(BlockPos.containing(x, y + 0.4, z)).isAir()) { ax = x; ay = y; az = z; return true; }
        }
        ax = eye.x + hx * 0.9; ay = eye.y - 0.75; az = eye.z + hz * 0.9;
        return true;
    }

    private static void remove() {
        if (entity != null) {
            try { entity.discard(); } catch (Exception ignored) { /* already gone */ }
        }
        entity = null;
        entityStack = ItemStack.EMPTY;
    }

    /** Leaving the world: drop the entity (the new world gets a fresh one). */
    public static void reset() {
        remove();
        worldFailed = false;
    }

    private static boolean create(Minecraft mc, ItemStack want) {
        try {
            ItemStack one = want.copy();
            one.setCount(1);
            ItemEntity e = new ItemEntity(mc.level, ax, ay, az, one);
            e.setNoGravity(true);
            e.setDeltaMovement(Vec3.ZERO);
            e.setId(FAKE_ID);
            tryCall(e, "setNeverPickUp");
            tryCall(e, "setUnlimitedLifetime");
            e.setPos(ax, ay, az);
            if (!addToLevel(mc.level, e) || mc.level.getEntity(FAKE_ID) == null) return false;
            entity = e;
            entityStack = want.copy();
            // a burst of dust as it appears
            for (int i = 0; i < 14; i++) puff(mc, 0.55);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private static void puff(Minecraft mc, double radius) {
        var r = ThreadLocalRandom.current();
        double a = r.nextDouble() * Math.PI * 2, d = radius * (0.5 + 0.5 * r.nextDouble());
        mc.level.addParticle(ParticleTypes.POOF, ax + Math.cos(a) * d, ay + 0.02, az + Math.sin(a) * d,
                Math.cos(a) * 0.01, 0.012, Math.sin(a) * 0.01);
    }

    /** Call every client tick: creates, keeps and removes the floating item. */
    public static void tick(Minecraft mc) {
        boolean on = Config.I.aucHolo && !Config.I.aucHoloFlat && mc.level != null && mc.player != null && !WinCelebration.active();
        ItemStack want = on ? wanted() : ItemStack.EMPTY;
        if (want.isEmpty()) { remove(); return; }
        if (worldFailed) return;
        tickN++;

        if (entity != null && (entity.isRemoved() || entity.level() != mc.level)) entity = null;
        if (entity != null && mc.player.distanceToSqr(ax, ay, az) > 12 * 12) remove(); // you walked away: bring it back to you
        if (entity != null && !ItemStack.isSameItem(entityStack, want)) remove();
        if (entity == null) {
            anchor(mc);
            if (!create(mc, want)) { worldFailed = true; entity = null; }
            return;
        }
        // a slow trickle of dust around the base
        if (tickN % 4 == 0) puff(mc, 0.5);
    }

    /** True while the floating item and its label are up, so the big panel isn't needed. */
    static boolean showsLabel() { return Config.I.aucHolo && !Config.I.aucHoloFlat && !worldFailed && entity != null; }

    // ---------- label ----------
    private static int argb(int rgb, float a) {
        return (Math.max(0, Math.min(255, Math.round(a * 255))) << 24) | (rgb & 0xFFFFFF);
    }

    private static String fmtTime(long s) {
        return (s >= 3600 ? (s / 3600) + ":" : "") + String.format("%02d:%02d", (s % 3600) / 60, s % 60);
    }

    public static void draw(GuiGraphicsExtractor g, DeltaTracker delta) {
        if (!Config.I.aucHolo) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || WinCelebration.active()) return;
        ItemStack want = wanted();
        if (want.isEmpty()) { shown = ItemStack.EMPTY; return; }
        if (Config.I.aucHoloFlat || worldFailed || entity == null) { drawFlat(g, mc, want); return; }
        drawLabel(g, mc, delta, want);
    }

    private static void drawLabel(GuiGraphicsExtractor g, Minecraft mc, DeltaTracker delta, ItemStack want) {
        float pt = delta.getGameTimeDeltaPartialTick(true);
        Vec3 eye = mc.player.getEyePosition(pt);
        double yaw = Math.toRadians(mc.player.getViewYRot(pt)), pit = Math.toRadians(mc.player.getViewXRot(pt));
        double fx = -Math.sin(yaw) * Math.cos(pit), fy = -Math.sin(pit), fz = Math.cos(yaw) * Math.cos(pit);
        double rx = -Math.cos(yaw), rz = -Math.sin(yaw);
        double ux = -rz * fy, uy = rz * fx - rx * fz, uz = rx * fy;
        double vx = ax - eye.x, vy = ay + 0.95 - eye.y, vz = az - eye.z;
        double d = vx * fx + vy * fy + vz * fz;
        if (d < 0.2) return;
        int W = mc.getWindow().getGuiScaledWidth(), H = mc.getWindow().getGuiScaledHeight();
        double fov = ViewFov.degrees(mc, pt);
        double focal = (H / 2.0) / Math.tan(Math.toRadians(fov) / 2);
        double sx = W / 2.0 + (vx * rx + vz * rz) / d * focal;
        double sy = H / 2.0 - (vx * ux + vy * uy + vz * uz) / d * focal;
        if (sx < -80 || sx > W + 80 || sy < -40 || sy > H + 40) return;

        var a = ChimiMenuClient.auction;
        java.util.List<String> lines = new java.util.ArrayList<>(); // item name, time, then the top 3 bids
        if (a != null && !a.isOver()) {
            lines.add(a.prize);
            lines.add(fmtTime(a.secondsLeft()));
            var top = a.leaderboard();
            if (top.isEmpty()) lines.add("No bids yet");
            for (int i = 0; i < Math.min(3, top.size()); i++) {
                lines.add((i + 1) + ". " + top.get(i).getKey() + "  $" + EconomyCore.format(top.get(i).getValue()));
            }
        } else if (ChimiMenuClient.auctionPending()) {
            lines.add(ChimiMenuClient.pendingPrize());
            lines.add("Starts in " + ChimiMenuClient.pendingSecondsLeft() + "s");
        } else {
            lines.add(want.getHoverName().getString());
        }

        float sc = 1.25f;
        g.pose().pushMatrix();
        g.pose().translate((float) sx, (float) sy);
        g.pose().scale(sc, sc);
        int yy = -lines.size() * 10;
        for (int i = 0; i < lines.size(); i++) { // just floating text, no menu box
            String line = lines.get(i);
            HudText.draw(g, mc, line, -HudText.width(mc, line) / 2, yy, i == 0 ? 0xFFFFFFFF : i == 2 ? 0xFFFFD24A : 0xFFD0D4E6);
            yy += 10;
        }
        g.pose().popMatrix();
    }

    // ---------- flat fallback (the earlier hologram) ----------
    private static void ellipse(GuiGraphicsExtractor g, float cx, float cy, float rx, float ry, int color) {
        int n = Math.max(1, (int) Math.ceil(ry));
        for (int i = -n; i <= n; i++) {
            double k = Math.sqrt(Math.max(0, 1 - (i * i) / (double) (n * n)));
            int half = (int) Math.round(rx * k);
            int y = Math.round(cy + i);
            g.fill(Math.round(cx) - half, y, Math.round(cx) + half, y + 1, color);
        }
    }

    private static void drawFlat(GuiGraphicsExtractor g, Minecraft mc, ItemStack want) {
        long now = System.currentTimeMillis();
        if (shown.isEmpty() || !ItemStack.isSameItem(shown, want)) { shown = want; shownSince = now; }
        double t = (now - shownSince) / 1000.0;
        double e = Math.min(1, t / 0.55);
        float pop = (float) (e < 1 ? Math.sin(e * Math.PI * 0.5) * (1 + 0.18 * Math.sin(e * Math.PI)) : 1);
        float fade = 1f;
        if (!live()) fade = (float) Math.max(0, Math.min(1, (previewUntil - now) / 600.0));
        if (fade <= 0) return;

        int W = mc.getWindow().getGuiScaledWidth(), H = mc.getWindow().getGuiScaledHeight();
        float size = Math.max(2f, Math.min(12f, Config.I.aucHoloSize / 10f));
        float cx = W / 2f;
        float cy = H * 0.30f + (float) Math.sin(t * 2.2) * 4f;
        float k = size * pop;

        float pulse = (float) (0.5 + 0.5 * Math.sin(t * 3));
        for (int i = 3; i >= 1; i--) {
            float r = 8f * k * (0.7f + i * 0.18f);
            ellipse(g, cx, cy, r, r * 0.9f, argb(0xB48CFF, (0.05f + 0.03f * pulse) * fade));
        }
        ellipse(g, cx, cy + 8f * k + 6f, 7f * k * 0.9f, 2f + k * 0.5f, argb(0x000000, 0.28f * fade));

        float cos = (float) Math.cos(t * 2.4);
        float sx = Math.abs(cos) < 0.06f ? (cos < 0 ? -0.06f : 0.06f) : cos;
        g.pose().pushMatrix();
        g.pose().translate(cx, cy);
        g.pose().scale(sx * k, k);
        g.item(shown, -8, -8);
        g.pose().popMatrix();

        for (int i = 0; i < 6; i++) {
            double o = t * 1.3 + i * (Math.PI * 2 / 6);
            float px = cx + (float) Math.cos(o) * 11f * k;
            float py = cy + (float) Math.sin(o) * 4f * k + (float) Math.sin(t * 4 + i) * 2f;
            float tw = (float) (0.4 + 0.6 * Math.abs(Math.sin(t * 5 + i * 1.7)));
            int s = i % 2 == 0 ? 2 : 1;
            g.fill(Math.round(px), Math.round(py), Math.round(px) + s, Math.round(py) + s, argb(0xFFF3B0, tw * fade * pop));
        }
    }
}
