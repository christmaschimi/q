package com.chimi.menu;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.network.chat.Component;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Saves the normal Minecraft chat (payments, server messages, player chat) to config/chimismenu/chatlog.txt as it arrives, and puts
 * the last lines back into the chat window when you join a server. So if you lag out or the game crashes, nothing you missed is lost.
 * The file is plain text, one line per chat line: [2026-12-13 14:05:01] text
 */
public final class ChatLog {
    private ChatLog() {}

    private static final int RESTORE_LINES = 100;   // how many lines come back in the chat window
    private static final int KEEP_LINES = 2000;     // the file is cut down to this many lines at startup
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final Pattern LINE = Pattern.compile("^\\[(\\d{4}-\\d{2}-\\d{2}) (\\d{2}:\\d{2}):\\d{2}] (.*)$");

    private static volatile Path dir = Path.of(".");
    private static final ExecutorService IO = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "chimi-chatlog");
        t.setDaemon(true);
        return t;
    });

    private static Path file() { return dir.resolve("chatlog.txt"); }

    /** Call once at startup. Trims an overlong file. */
    public static void init(Path folder) {
        dir = folder;
        try {
            Path f = file();
            if (!Files.exists(f)) return;
            List<String> all = Files.readAllLines(f, StandardCharsets.UTF_8);
            if (all.size() > KEEP_LINES) {
                Files.write(f, all.subList(all.size() - KEEP_LINES, all.size()), StandardCharsets.UTF_8);
            }
        } catch (Exception ignored) {
            // a damaged log must never stop the game from starting
        }
    }

    /** Saves one chat line right away (on a background thread, so the game never waits for the disk). */
    public static void add(String text) {
        if (text == null) return;
        String t = text.replace('\r', ' ').replace('\n', ' ').trim();
        if (t.isEmpty()) return;
        String line = "[" + LocalDateTime.now().format(STAMP) + "] " + t + System.lineSeparator();
        IO.execute(() -> {
            try {
                Files.createDirectories(dir);
                Files.writeString(file(), line, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            } catch (Exception ignored) {
                // disk problem: skip this line
            }
        });
    }

    /** Puts the last saved lines (in grey, with their time) into the chat window. Called when joining a server. */
    public static void restore(Minecraft mc) {
        List<String> lines = new ArrayList<>();
        try {
            Path f = file();
            if (!Files.exists(f)) return;
            List<String> all = Files.readAllLines(f, StandardCharsets.UTF_8);
            for (int i = Math.max(0, all.size() - RESTORE_LINES); i < all.size(); i++) lines.add(all.get(i));
        } catch (Exception e) {
            return;
        }
        if (lines.isEmpty()) return;
        String today = java.time.LocalDate.now().toString();
        ChatComponent chat = mc.gui.hud.getChat();
        say(chat, "--- Chat from before you left ---");
        for (String l : lines) {
            Matcher m = LINE.matcher(l);
            String shown = l;
            if (m.matches()) shown = "[" + (m.group(1).equals(today) ? "" : m.group(1).substring(5) + " ") + m.group(2) + "] " + m.group(3);
            say(chat, shown);
        }
        say(chat, "--- End of saved chat ---");
    }

    private static void say(ChatComponent chat, String text) {
        chat.addClientSystemMessage(Component.literal(text).withStyle(ChatFormatting.GRAY));
    }
}
