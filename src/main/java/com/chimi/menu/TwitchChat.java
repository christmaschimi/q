package com.chimi.menu;

import javax.net.ssl.SSLSocketFactory;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Random;

/**
 * Reads a Twitch channel's chat. Uses Twitch's chat server (IRC) with an anonymous "justinfan" login, which can read chat
 * but not write, so no account, token or password is needed. Reconnects by itself if the connection drops.
 */
final class TwitchChat extends LiveChat.Source {
    // changeable so the code can be tested against a local server
    static String host = "irc.chat.twitch.tv";
    static int port = 6697;
    static boolean tls = true;

    private volatile Socket sock;

    TwitchChat() { super(1); }

    /** Accepts "name", "#name", "@name" or a twitch.tv link. Empty if it isn't a valid channel name. */
    static String channel(String input) {
        String s = input == null ? "" : input.trim();
        int q = s.indexOf('?');
        if (q >= 0) s = s.substring(0, q);
        s = s.replaceFirst("(?i)^(https?://)?(www\\.|m\\.)?twitch\\.tv/", "");
        int sl = s.indexOf('/');
        if (sl >= 0) s = s.substring(0, sl);
        while (s.startsWith("#") || s.startsWith("@")) s = s.substring(1);
        s = s.toLowerCase();
        return s.matches("[a-z0-9_]{1,25}") ? s : "";
    }

    record Irc(String tags, String prefix, String cmd, String rest) {}

    static Irc parse(String line) {
        String tags = "", prefix = "";
        int i = 0;
        if (line.startsWith("@")) {
            int sp = line.indexOf(' ');
            if (sp < 0) return null;
            tags = line.substring(1, sp);
            i = sp + 1;
        }
        if (i < line.length() && line.charAt(i) == ':') {
            int sp = line.indexOf(' ', i);
            if (sp < 0) return null;
            prefix = line.substring(i + 1, sp);
            i = sp + 1;
        }
        int sp = line.indexOf(' ', i);
        String cmd = sp < 0 ? line.substring(i) : line.substring(i, sp);
        String rest = sp < 0 ? "" : line.substring(sp + 1);
        return new Irc(tags, prefix, cmd, rest);
    }

    static String tag(String tags, String key) {
        for (String part : tags.split(";")) {
            int eq = part.indexOf('=');
            if (eq > 0 && part.substring(0, eq).equals(key)) return unescape(part.substring(eq + 1));
        }
        return "";
    }

    private static String unescape(String v) {
        if (v.indexOf('\\') < 0) return v;
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < v.length(); i++) {
            char c = v.charAt(i);
            if (c == '\\' && i + 1 < v.length()) {
                char n = v.charAt(++i);
                switch (n) {
                    case 's' -> b.append(' ');
                    case ':' -> b.append(';');
                    case 'n' -> b.append(' ');
                    case 'r' -> { }
                    default -> b.append(n);
                }
            } else {
                b.append(c);
            }
        }
        return b.toString();
    }

    private static void send(BufferedWriter out, String line) throws IOException {
        out.write(line);
        out.write("\r\n");
        out.flush();
    }

    @Override
    void closeNow() {
        Socket s = sock;
        if (s != null) {
            try { s.close(); } catch (IOException ignored) { /* closing */ }
        }
    }

    @Override
    void run(String input, int g) throws Exception {
        String ch = channel(input);
        if (ch.isEmpty()) {
            set(g, LiveChat.ERROR, "Type a Twitch channel name");
            return;
        }
        int wait = 3000;
        while (alive(g)) {
            try {
                Socket raw = new Socket();
                raw.connect(new InetSocketAddress(host, port), 10_000);
                Socket s = tls ? ((SSLSocketFactory) SSLSocketFactory.getDefault()).createSocket(raw, host, port, true) : raw;
                s.setSoTimeout(6 * 60_000); // Twitch pings about every 5 minutes
                sock = s;
                BufferedWriter out = new BufferedWriter(new OutputStreamWriter(s.getOutputStream(), StandardCharsets.UTF_8));
                BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
                send(out, "CAP REQ :twitch.tv/tags twitch.tv/commands");
                send(out, "PASS SCHMOOPIIE");
                send(out, "NICK justinfan" + (10000 + new Random().nextInt(80000)));
                send(out, "JOIN #" + ch);
                String line;
                while (alive(g) && (line = in.readLine()) != null) {
                    if (!handle(line, out, ch, g)) break;
                    wait = 3000;
                }
            } catch (IOException e) {
                if (!alive(g)) return;
            } finally {
                closeNow();
            }
            if (!alive(g)) return;
            set(g, LiveChat.CONNECTING, "Reconnecting...");
            Thread.sleep(wait);
            wait = Math.min(wait * 2, 20_000);
        }
    }

    /** Handles one line from the server. Returns false when the server asks us to reconnect. */
    private boolean handle(String line, BufferedWriter out, String ch, int g) throws IOException {
        if (line.startsWith("PING")) {
            send(out, "PONG" + line.substring(4));
            return true;
        }
        Irc m = parse(line);
        if (m == null) return true;
        switch (m.cmd()) {
            case "366" -> set(g, LiveChat.CONNECTED, "Connected to #" + ch);
            case "RECONNECT" -> { return false; }
            case "NOTICE" -> {
                String low = m.rest().toLowerCase();
                if (low.contains("login") && low.contains("unsuccessful")) set(g, LiveChat.ERROR, "Twitch refused the connection");
            }
            case "PRIVMSG" -> {
                int at = m.rest().indexOf(" :");
                if (at < 0) return true;
                String text = m.rest().substring(at + 2);
                if (text.startsWith("\u0001ACTION ")) text = text.substring(8).replace("\u0001", "");
                String user = tag(m.tags(), "display-name");
                if (user.isEmpty()) {
                    int bang = m.prefix().indexOf('!');
                    user = bang > 0 ? m.prefix().substring(0, bang) : m.prefix();
                }
                int color = LiveChat.COLORS[1];
                String c = tag(m.tags(), "color");
                if (c.matches("#[0-9A-Fa-f]{6}")) color = LiveChat.readable(0xFF000000 | Integer.parseInt(c.substring(1), 16));
                say(user, text, color);
            }
            default -> { }
        }
        return true;
    }
}
