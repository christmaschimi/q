package com.chimi.menu;

import net.minecraft.client.Minecraft;

import java.lang.reflect.Method;

/**
 * The field of view the game is drawing the world with right now, so the block outline and hologram stay on the world
 * while Zoomify, a spyglass or sprinting change it. In 26.x this lives on the Camera (Zoomify hooks it there).
 */
final class ViewFov {
    private ViewFov() {}

    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("chimismenu");
    private static boolean failed;

    /** Vertical FOV in degrees. */
    static double degrees(Minecraft mc, float partialTick) {
        if (!failed) {
            try {
                Object camera = camera(mc.gameRenderer);
                double fov = ((Number) camera.getClass().getMethod("getFov").invoke(camera)).doubleValue();
                if (fov >= 0.1 && fov <= 179) return fov;
            } catch (Exception e) {
                failed = true;
                LOG.warn("[Chimi Menu] Could not read the live FOV ({}); zoom will not line up.", e.toString());
            }
        }
        return mc.options.fov().get();
    }

    private static Object camera(Object renderer) throws Exception {
        for (Method m : renderer.getClass().getMethods()) {
            if (m.getParameterCount() == 0 && m.getReturnType().getSimpleName().equals("Camera")) return m.invoke(renderer);
        }
        throw new NoSuchMethodException("camera getter");
    }
}
