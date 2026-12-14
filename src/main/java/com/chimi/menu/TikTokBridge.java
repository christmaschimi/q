package com.chimi.menu;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CountDownLatch;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;

/**
 * TikTok live chat, all in Java (no Python). TikTok signs its live connection, so the connection goes through Euler Stream's
 * WebSocket service (wss://ws.eulerstream.com?uniqueId=NAME&apiKey=KEY), which signs and connects for us and sends the chat on.
 * You type your TikTok username; Euler needs a free account key (put in the box on the Live Chat page).
 *
 * Messages can arrive as JSON text or as protobuf bytes; both are read here. Not an official TikTok feature: if Euler or TikTok change
 * things it can stop working, and the menu shows the reason it was given.
 */
final class TikTokBridge extends LiveChat.Source {
    private static final Pattern URL_USER = Pattern.compile("tiktok\\.com/@([A-Za-z0-9._]+)", Pattern.CASE_INSENSITIVE);

    /** Changeable so the code can be tested against a local server. */
    static volatile String endpoint = "wss://ws.eulerstream.com";

    private volatile WebSocket ws;

    TikTokBridge() { super(0); }

    /** Accepts "name", "@name" or a tiktok.com/@name link. Empty if it isn't a valid username. */
    static String username(String input) {
        String s = input == null ? "" : input.trim();
        Matcher m = URL_USER.matcher(s);
        if (m.find()) s = m.group(1);
        while (s.startsWith("@")) s = s.substring(1);
        return s.matches("[A-Za-z0-9._]{1,40}") ? s : "";
    }

    @Override
    void closeNow() {
        WebSocket w = ws;
        if (w != null) w.abort();
    }

    /** Friendly text for the close codes Euler Stream documents; null for a normal end. */
    static String closeReason(int code, String reason, String user, boolean hasKey) {
        return switch (code) {
            case 4404 -> "@" + user + " is not live right now";
            case 4401 -> hasKey ? "Euler Stream refused the key. Check it at eulerstream.com"
                    : "TikTok chat needs a free key: sign up at eulerstream.com and paste it in the TikTok key box";
            case 4400 -> "Euler Stream says that TikTok username isn't valid";
            case 4403 -> "This Euler Stream key can't open that account";
            case 4429 -> "Too many connections on your Euler Stream key. Disconnect others first";
            case 4005 -> "The TikTok live ended";
            case 4006 -> "No chat arrived for a while, connection closed";
            case 4500 -> "TikTok closed the connection";
            case 4555 -> "Reached the 8 hour limit, press Connect again";
            default -> reason != null && !reason.isBlank() ? "Disconnected: " + reason : "Disconnected (code " + code + ")";
        };
    }

    @Override
    void run(String input, int g) throws Exception {
        String user = username(input);
        if (user.isEmpty()) {
            set(g, LiveChat.ERROR, "Type your TikTok username");
            return;
        }
        String key = LiveChat.tiktokKey == null ? "" : LiveChat.tiktokKey.trim();
        String url = endpoint + "?uniqueId=" + URLEncoder.encode(user, StandardCharsets.UTF_8)
                + (key.isEmpty() ? "" : "&apiKey=" + URLEncoder.encode(key, StandardCharsets.UTF_8));
        set(g, LiveChat.CONNECTING, "Connecting to @" + user + " ...");

        CountDownLatch done = new CountDownLatch(1);
        final int[] closeCode = {0};
        final String[] closeText = {null};
        final String[] failure = {null};

        WebSocket.Listener listener = new WebSocket.Listener() {
            private final StringBuilder text = new StringBuilder();
            private final ByteArrayOutputStream bin = new ByteArrayOutputStream();

            @Override
            public void onOpen(WebSocket w) {
                set(g, LiveChat.CONNECTED, "Connected to @" + user + " (waiting for chat)");
                w.request(1);
            }

            @Override
            public CompletionStage<?> onText(WebSocket w, CharSequence data, boolean last) {
                text.append(data);
                if (last) {
                    String t = text.toString();
                    text.setLength(0);
                    try { handleText(t); } catch (RuntimeException ignored) { /* one bad frame must not end the chat */ }
                }
                w.request(1);
                return null;
            }

            @Override
            public CompletionStage<?> onBinary(WebSocket w, java.nio.ByteBuffer data, boolean last) {
                byte[] part = new byte[data.remaining()];
                data.get(part);
                bin.writeBytes(part);
                if (last) {
                    byte[] all = bin.toByteArray();
                    bin.reset();
                    try { handleBinary(all); } catch (RuntimeException ignored) { /* skip frames we can't read */ }
                }
                w.request(1);
                return null;
            }

            @Override
            public CompletionStage<?> onClose(WebSocket w, int code, String reason) {
                closeCode[0] = code;
                closeText[0] = reason;
                done.countDown();
                return null;
            }

            @Override
            public void onError(WebSocket w, Throwable error) {
                failure[0] = LiveChat.brief(error);
                done.countDown();
            }

            private void handleText(String t) {
                if (!t.isBlank() && t.charAt(0) == '{' || t.startsWith("[")) {
                    readJson(MiniJson.parse(t));
                }
            }

            private void handleBinary(byte[] b) {
                if (b.length >= 2 && (b[0] & 255) == 0x1f && (b[1] & 255) == 0x8b) b = gunzip(b);
                if (b == null) return;
                // a JSON text sent as bytes
                if (b.length > 0 && (b[0] == '{' || b[0] == '[')) {
                    Object j = MiniJson.parse(new String(b, StandardCharsets.UTF_8));
                    if (j != null) { readJson(j); return; }
                }
                scanProto(b, 0);
            }

            private void readJson(Object root) {
                if (root == null) return;
                if (root instanceof List<?> l) { for (Object o : l) readJson(o); return; }
                Object msgs = MiniJson.at(root, "messages");
                if (msgs == null) msgs = MiniJson.at(root, "data", "messages");
                if (msgs instanceof List<?> l) { for (Object o : l) readJson(o); return; }
                String type = String.valueOf(firstNonNull(MiniJson.at(root, "type"), MiniJson.at(root, "method"), MiniJson.at(root, "event")));
                String low = type.toLowerCase();
                if (!(low.equals("chat") || low.contains("chatmessage"))) {
                    String err = MiniJson.str(MiniJson.at(root, "error"));
                    if (err != null) set(g, LiveChat.ERROR, err.length() > 90 ? err.substring(0, 90) : err);
                    return;
                }
                Object d = MiniJson.at(root, "data") != null ? MiniJson.at(root, "data") : root;
                String comment = firstStr(MiniJson.at(d, "comment"), MiniJson.at(d, "content"), MiniJson.at(d, "text"));
                String name = firstStr(MiniJson.at(d, "user", "nickname"), MiniJson.at(d, "user", "uniqueId"),
                        MiniJson.at(d, "user", "display_id"), MiniJson.at(d, "user", "displayId"), MiniJson.at(d, "nickname"), MiniJson.at(d, "uniqueId"));
                if (comment != null) say(name == null ? "?" : name, comment, LiveChat.COLORS[0]);
            }

            /**
             * Walks protobuf bytes. A pushed message looks like { string type = "WebcastChatMessage"; bytes payload }.
             * When that pair is found, the payload is read as a chat message (comment = field 3, user = field 2 with
             * nickname = field 3 and uniqueId = field 38); anything else is searched one level deeper.
             */
            private void scanProto(byte[] b, int depth) {
                if (depth > 6) return;
                List<Proto.Field> fields = Proto.parse(b);
                if (fields == null) return;
                boolean chatKind = false;
                for (Proto.Field f : fields) {
                    if (f.bytes != null) {
                        String s = Proto.text(f.bytes);
                        if (s != null && s.equals("WebcastChatMessage")) chatKind = true;
                    }
                }
                if (chatKind) {
                    for (Proto.Field f : fields) {
                        if (f.bytes != null && Proto.text(f.bytes) == null) readChat(f.bytes);
                    }
                    return;
                }
                for (Proto.Field f : fields) {
                    if (f.bytes == null || f.bytes.length < 2) continue;
                    byte[] sub = f.bytes;
                    if ((sub[0] & 255) == 0x1f && (sub[1] & 255) == 0x8b) { sub = gunzip(sub); if (sub == null) continue; }
                    if (Proto.text(sub) != null) continue;
                    scanProto(sub, depth + 1);
                }
            }

            private void readChat(byte[] payload) {
                List<Proto.Field> fields = Proto.parse(payload);
                if (fields == null) return;
                String comment = null, nick = null, uid = null;
                for (Proto.Field f : fields) {
                    if (f.bytes == null) continue;
                    if (f.number == 3) comment = Proto.text(f.bytes);
                    if (f.number == 2) {
                        List<Proto.Field> u = Proto.parse(f.bytes);
                        if (u == null) continue;
                        for (Proto.Field uf : u) {
                            if (uf.bytes == null) continue;
                            if (uf.number == 3) nick = Proto.text(uf.bytes);
                            if (uf.number == 38) uid = Proto.text(uf.bytes);
                        }
                    }
                }
                if (comment != null) say(firstStr(nick, uid, "?"), comment, LiveChat.COLORS[0]);
            }
        };

        HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();
        CompletableFuture<WebSocket> cf = http.newWebSocketBuilder().connectTimeout(Duration.ofSeconds(15)).buildAsync(URI.create(url), listener);
        try {
            ws = cf.get();
        } catch (java.util.concurrent.ExecutionException e) {
            Throwable c = e.getCause() == null ? e : e.getCause();
            String m = LiveChat.brief(c);
            // A refused handshake means the service said no before connecting (usually the key)
            if (m.contains("401") || m.contains("403")) m = closeReason(4401, null, user, !key.isEmpty());
            else if (m.contains("404")) m = "@" + user + " is not live right now";
            set(g, LiveChat.ERROR, m);
            return;
        }
        while (alive(g) && !done.await(500, java.util.concurrent.TimeUnit.MILLISECONDS)) {
            // keep waiting; the connection ends when the server closes it or Disconnect is pressed
        }
        if (!alive(g)) { closeNow(); return; }
        if (failure[0] != null) {
            set(g, LiveChat.ERROR, "Connection lost: " + failure[0]);
        } else if (closeCode[0] == 1000 && closeText[0] == null) {
            set(g, LiveChat.ERROR, "Disconnected");
        } else {
            set(g, LiveChat.ERROR, closeReason(closeCode[0], closeText[0], user, !key.isEmpty()));
        }
    }

    private static Object firstNonNull(Object... o) {
        for (Object x : o) if (x != null) return x;
        return "";
    }

    private static String firstStr(Object... o) {
        for (Object x : o) if (x instanceof String s && !s.isBlank()) return s;
        return null;
    }

    private static byte[] gunzip(byte[] b) {
        try (GZIPInputStream in = new GZIPInputStream(new ByteArrayInputStream(b))) {
            return in.readAllBytes();
        } catch (Exception e) {
            return null;
        }
    }

    /** Minimal protobuf reader: fields with their raw bytes (length-delimited) or number (varint). Enough to find strings and sub-messages. */
    static final class Proto {
        static final class Field {
            int number;
            byte[] bytes; // set for length-delimited fields
        }

        /** All fields of one message, or null if the bytes are not a well-formed message. */
        static List<Field> parse(byte[] b) {
            List<Field> out = new ArrayList<>();
            int[] pos = {0};
            try {
                while (pos[0] < b.length) {
                    long tag = varint(b, pos);
                    int wire = (int) (tag & 7);
                    Field f = new Field();
                    f.number = (int) (tag >>> 3);
                    if (f.number <= 0) return null;
                    switch (wire) {
                        case 0 -> varint(b, pos);
                        case 1 -> pos[0] += 8;
                        case 5 -> pos[0] += 4;
                        case 2 -> {
                            long len = varint(b, pos);
                            if (len < 0 || pos[0] + len > b.length) return null;
                            f.bytes = java.util.Arrays.copyOfRange(b, pos[0], pos[0] + (int) len);
                            pos[0] += (int) len;
                        }
                        default -> { return null; }
                    }
                    if (pos[0] > b.length) return null;
                    out.add(f);
                }
            } catch (RuntimeException e) {
                return null;
            }
            return out;
        }

        private static long varint(byte[] b, int[] pos) {
            long v = 0;
            for (int shift = 0; shift < 70; shift += 7) {
                if (pos[0] >= b.length) throw new IllegalStateException("end");
                int c = b[pos[0]++] & 255;
                v |= (long) (c & 0x7F) << shift;
                if ((c & 0x80) == 0) return v;
            }
            throw new IllegalStateException("varint");
        }

        /** The bytes as text if they are valid readable UTF-8 (so they are a string, not a sub-message), else null. */
        static String text(byte[] b) {
            if (b.length == 0) return "";
            try {
                String s = StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(b)).toString();
                for (int i = 0; i < s.length(); i++) {
                    char c = s.charAt(i);
                    if (c < 32 && c != '\n' && c != '\t' && c != '\r') return null;
                }
                return s;
            } catch (java.nio.charset.CharacterCodingException e) {
                return null;
            }
        }
    }
}
