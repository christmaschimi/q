package com.chimi.menu;

import java.util.ArrayList;
import java.util.List;
import java.util.function.ToIntFunction;

/** Splits text into lines that fit a pixel width. Kept free of Minecraft code so it can be tested on its own. */
final class Wrap {
    private Wrap() {}

    /**
     * @param firstW   pixels available on the first line
     * @param nextW    pixels available on the lines after it
     * @param maxLines most lines to return; if the text is longer the last line ends with ".."
     */
    static List<String> wrap(String text, int firstW, int nextW, int maxLines, ToIntFunction<String> width) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean cut = false;
        for (String word : text.split(" ")) {
            if (word.isEmpty()) continue;
            int avail = out.isEmpty() ? firstW : nextW;
            String tryLine = cur.length() == 0 ? word : cur + " " + word;
            if (width.applyAsInt(tryLine) <= avail) {
                cur.setLength(0);
                cur.append(tryLine);
                continue;
            }
            if (cur.length() > 0) {
                out.add(cur.toString());
                cur.setLength(0);
                if (out.size() >= maxLines) { cut = true; break; }
                avail = nextW;
            }
            // a single word wider than the line: break it by characters
            String rest = word;
            while (width.applyAsInt(rest) > avail && rest.length() > 1) {
                int n = rest.length() - 1;
                while (n > 1 && width.applyAsInt(rest.substring(0, n)) > avail) n--;
                out.add(rest.substring(0, n));
                rest = rest.substring(n);
                if (out.size() >= maxLines) { cut = true; break; }
                avail = nextW;
            }
            if (cut) break;
            cur.append(rest);
        }
        if (!cut && cur.length() > 0) {
            out.add(cur.toString());
            if (out.size() > maxLines) { out = new ArrayList<>(out.subList(0, maxLines)); cut = true; }
        }
        if (cut && !out.isEmpty()) {
            int last = out.size() - 1;
            String s = out.get(last);
            while (s.length() > 1 && width.applyAsInt(s + "..") > (last == 0 ? firstW : nextW)) s = s.substring(0, s.length() - 1);
            out.set(last, s + "..");
        }
        if (out.isEmpty()) out.add("");
        return out;
    }
}
