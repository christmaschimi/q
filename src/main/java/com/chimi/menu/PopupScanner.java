package com.chimi.menu;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Catches the popups servers draw in the middle of the screen: the action bar (text above the hotbar), titles and subtitles.
 * DonutSMP shows a sale there (a money symbol and a number), not in chat. Fabric has no event for titles, so this reads every
 * Component field of the in-game HUD each tick and reports it when the server replaces it with a new one.
 * Uses reflection, so it doesn't depend on exact game names; if the HUD class doesn't fit, it switches itself off.
 */
public final class PopupScanner {
    private PopupScanner() {}

    private static Field[] fields;
    private static Object[] last;
    private static boolean primed;
    private static boolean broken;

    public static void reset() {
        primed = false;
        if (last != null) java.util.Arrays.fill(last, null);
    }

    public static void poll(Minecraft mc, Consumer<String> sink) {
        if (broken || mc.player == null) return;
        try {
            Object gui = mc.gui;
            if (fields == null) {
                List<Field> list = new ArrayList<>();
                for (Field f : gui.getClass().getDeclaredFields()) {
                    if (Modifier.isStatic(f.getModifiers()) || !Component.class.isAssignableFrom(f.getType())) continue;
                    f.setAccessible(true);
                    list.add(f);
                }
                fields = list.toArray(new Field[0]);
                last = new Object[fields.length];
                if (fields.length == 0) { broken = true; return; }
            }
            boolean first = !primed; // whatever is on screen when you join is old news
            primed = true;
            for (int i = 0; i < fields.length; i++) {
                Object v = fields[i].get(gui);
                if (v == last[i]) continue;
                last[i] = v;
                if (!first && v != null) sink.accept(((Component) v).getString());
            }
        } catch (Exception e) {
            broken = true; // the normal message event still works
        }
    }
}
