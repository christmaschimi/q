package com.chimi.menu;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads a YouTube live stream's chat from the same public chat page YouTube's own popout chat window uses.
 * No API key or login. This is not an official API, so YouTube can change it and break it; if that happens the
 * status shows what failed.
 *
 * Paste a watch link, a youtu.be link, a /live/ link or just the 11 character video id. A channel link
 * (youtube.com/@name) also works while that channel is live.
 */
final class YouTubeChat extends LiveChat.Source {
    // changeable so the code can be tested against a local server
    static String base = "https://www.youtube.com";

    private static final String UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36";
    private static final Pattern ID = Pattern.compile("^[A-Za-z0-9_-]{11}$");
    private static final Pattern IN_URL = Pattern.compile("(?:[?&]v=|/live/|youtu\\.be/|/embed/|/shorts/)([A-Za-z0-9_-]{11})");

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).followRedirects(HttpClient.Redirect.NORMAL).build();

    YouTubeChat() { super(2); }

    /** The video id in a pasted link, or null. */
    static String videoId(String input) {
        if (input == null) return null;
        String s = input.trim();
        if (ID.matcher(s).matches()) return s;
        Matcher m = IN_URL.matcher(s);
        return m.find() ? m.group(1) : null;
    }

    /** Channel links and @handles; returns the path to open ("/@name/live"), or null. */
    static String channelLivePath(String input) {
        String s = input == null ? "" : input.trim();
        Matcher m = Pattern.compile("(?i)(?:youtube\\.com)?/?(@[A-Za-z0-9._-]+|channel/UC[A-Za-z0-9_-]+)").matcher(s);
        if (!m.find()) return null;
        if (!s.startsWith("@") && !s.toLowerCase().contains("youtube.com")) return null;
        return "/" + m.group(1) + "/live";
    }

    private String get(String url) throws IOException, InterruptedException {
        HttpRequest r = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(15))
                .header("User-Agent", UA).header("Accept-Language", "en-US,en;q=0.9")
                .header("Cookie", "CONSENT=YES+1; SOCS=CAI").GET().build();
        HttpResponse<String> res = http.send(r, HttpResponse.BodyHandlers.ofString());
        if (res.statusCode() >= 400) throw new IOException(res.statusCode() == 429 ? "YouTube says too many requests, wait a minute" : "YouTube answered " + res.statusCode());
        return res.body();
    }

    private String post(String url, String json) throws IOException, InterruptedException {
        HttpRequest r = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(15))
                .header("User-Agent", UA).header("Content-Type", "application/json")
                .header("Cookie", "CONSENT=YES+1; SOCS=CAI")
                .POST(HttpRequest.BodyPublishers.ofString(json)).build();
        HttpResponse<String> res = http.send(r, HttpResponse.BodyHandlers.ofString());
        if (res.statusCode() >= 400) throw new IOException(res.statusCode() == 429 ? "YouTube says too many requests, wait a minute" : "YouTube answered " + res.statusCode());
        return res.body();
    }

    private static String group(String text, String regex) {
        Matcher m = Pattern.compile(regex).matcher(text);
        return m.find() ? m.group(1) : null;
    }

    private String resolveId(String input) throws IOException, InterruptedException {
        String id = videoId(input);
        if (id != null) return id;
        String path = channelLivePath(input);
        if (path == null) return null;
        String page = get(base + path);
        String canon = group(page, "<link rel=\"canonical\" href=\"[^\"]*[?&]v=([A-Za-z0-9_-]{11})\"");
        if (canon == null) canon = group(page, "\"videoId\":\"([A-Za-z0-9_-]{11})\"");
        return canon;
    }

    /** What we need to start reading a stream's chat. error != null means it can't be started (shown in the menu). */
    private static final class Start {
        String key, version = "2.20240101.00.00", continuation, error;
    }

    /** The JSON object assigned to ytInitialData in a page, or null. */
    static Object initialData(String page) {
        Matcher m = Pattern.compile("ytInitialData\"?\\]?\\s*=\\s*\\{").matcher(page);
        if (!m.find()) return null;
        return MiniJson.parseAt(page, m.end() - 1);
    }

    /** The first chat continuation token in a liveChatRenderer's continuations list. */
    static String continuationOf(Object renderer) {
        for (Object c : MiniJson.list(MiniJson.at(renderer, "continuations"))) {
            for (String kind : new String[]{"reloadContinuationData", "invalidationContinuationData", "timedContinuationData"}) {
                String t = MiniJson.str(MiniJson.at(c, kind, "continuation"));
                if (t != null) return t;
            }
        }
        return null;
    }

    /**
     * Finds the chat for a video. Tries the normal watch page first (what the YouTube site itself uses), then the popout chat page.
     * Each failure sets a reason that is shown in the menu.
     */
    private Start openChat(String id) throws IOException, InterruptedException {
        Start st = new Start();
        String why = null;

        // 1) the watch page
        String page = get(base + "/watch?v=" + id);
        if (page.contains("consent.youtube.com") && !page.contains("ytInitialData")) {
            why = "YouTube asked for cookie consent (try again)";
        }
        st.key = group(page, "\"INNERTUBE_API_KEY\":\"([^\"]+)\"");
        String ver = group(page, "\"INNERTUBE_CONTEXT_CLIENT_VERSION\":\"([^\"]+)\"");
        if (ver != null) st.version = ver;
        Object data = initialData(page);
        if (data != null) {
            Object chat = MiniJson.at(data, "contents", "twoColumnWatchNextResults", "conversationBar", "liveChatRenderer");
            if (chat != null) {
                if (Boolean.TRUE.equals(MiniJson.at(chat, "isReplay"))) {
                    st.error = "That stream is not live (it is a replay)";
                    return st;
                }
                st.continuation = continuationOf(chat);
                if (st.continuation != null) return st;
            }
            why = "No live chat on that video. Is it live with chat turned on?";
        } else if (why == null) {
            why = "Could not read YouTube's page (blocked or changed)";
        }

        // 2) the popout chat page
        try {
            String pop = get(base + "/live_chat?is_popout=1&v=" + id);
            if (st.key == null) st.key = group(pop, "\"INNERTUBE_API_KEY\":\"([^\"]+)\"");
            String pv = group(pop, "\"INNERTUBE_CONTEXT_CLIENT_VERSION\":\"([^\"]+)\"");
            if (pv != null) st.version = pv;
            Object pd = initialData(pop);
            st.continuation = continuationOf(MiniJson.at(pd, "contents", "liveChatRenderer"));
            if (st.continuation != null) return st;
        } catch (IOException ignored) {
            // keep the reason from the watch page
        }
        st.error = why;
        return st;
    }

    @Override
    void run(String input, int g) throws Exception {
        if (input == null || input.isBlank()) {
            set(g, LiveChat.ERROR, "Paste your YouTube live link");
            return;
        }
        int fails = 0;
        while (alive(g)) {
            try {
                String id = resolveId(input);
                if (id == null) {
                    set(g, LiveChat.ERROR, "That doesn't look like a YouTube live link");
                    return;
                }
                set(g, LiveChat.CONNECTING, "Opening the stream page...");
                Start st = openChat(id);
                if (st.error != null) {
                    set(g, LiveChat.ERROR, st.error);
                    return;
                }
                String key = st.key, ver = st.version, cont = st.continuation;
                set(g, LiveChat.CONNECTED, "Connected: youtube.com/watch?v=" + id);
                fails = 0;
                String url = base + "/youtubei/v1/live_chat/get_live_chat" + (key != null ? "?key=" + key + "&prettyPrint=false" : "?prettyPrint=false");
                Set<String> seen = new HashSet<>();
                ArrayDeque<String> order = new ArrayDeque<>();
                boolean first = true; // the first reply holds old messages; skip them so the screen doesn't fill up
                while (alive(g)) {
                    String body = "{\"context\":{\"client\":{\"clientName\":\"WEB\",\"clientVersion\":" + MiniJson.quote(ver)
                            + "}},\"continuation\":" + MiniJson.quote(cont) + "}";
                    Object root = MiniJson.parse(post(url, body));
                    Object lc = MiniJson.at(root, "continuationContents", "liveChatContinuation");
                    if (lc == null) {
                        set(g, LiveChat.ERROR, "The live chat ended");
                        return;
                    }
                    for (Object action : MiniJson.list(MiniJson.at(lc, "actions"))) {
                        Object item = MiniJson.at(action, "addChatItemAction", "item");
                        Object r = MiniJson.at(item, "liveChatTextMessageRenderer");
                        boolean paid = false;
                        if (r == null) { r = MiniJson.at(item, "liveChatPaidMessageRenderer"); paid = r != null; }
                        if (r == null) continue;
                        String mid = MiniJson.str(MiniJson.at(r, "id"));
                        if (mid != null) {
                            if (!seen.add(mid)) continue;
                            order.addLast(mid);
                            while (order.size() > 600) seen.remove(order.pollFirst());
                        }
                        if (first) continue;
                        String text = runsText(MiniJson.at(r, "message", "runs"));
                        if (paid) {
                            String amount = MiniJson.str(MiniJson.at(r, "purchaseAmountText", "simpleText"));
                            text = ((amount == null ? "" : "[" + amount + "] ") + text).trim();
                        }
                        say(MiniJson.str(MiniJson.at(r, "authorName", "simpleText")), text, LiveChat.COLORS[2]);
                    }
                    first = false;
                    Object next = null;
                    for (Object c : MiniJson.list(MiniJson.at(lc, "continuations"))) {
                        for (String kind : new String[]{"invalidationContinuationData", "timedContinuationData", "reloadContinuationData"}) {
                            Object d = MiniJson.at(c, kind);
                            if (d != null) { next = d; break; }
                        }
                        if (next != null) break;
                    }
                    String nc = MiniJson.str(MiniJson.at(next, "continuation"));
                    if (nc == null) {
                        set(g, LiveChat.ERROR, "The live chat ended");
                        return;
                    }
                    cont = nc;
                    long ms = MiniJson.num(MiniJson.at(next, "timeoutMs"), 3000);
                    Thread.sleep(Math.max(800, Math.min(ms, 8000)));
                }
            } catch (IOException e) {
                if (!alive(g)) return;
                if (++fails > 6) {
                    set(g, LiveChat.ERROR, "Lost connection: " + LiveChat.brief(e));
                    return;
                }
                set(g, LiveChat.CONNECTING, "Reconnecting...");
                Thread.sleep(4000);
            }
        }
    }

    /** Plain text of a message; emoji are left out (the game font can't draw them). */
    static String runsText(Object runs) {
        StringBuilder b = new StringBuilder();
        List<?> l = MiniJson.list(runs);
        for (Object run : l) {
            String t = MiniJson.str(MiniJson.at(run, "text"));
            if (t != null) b.append(t);
        }
        return b.toString();
    }
}
