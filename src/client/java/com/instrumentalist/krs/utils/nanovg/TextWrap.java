package com.instrumentalist.krs.utils.nanovg;

import org.nvgu.util.NVGFont;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Breaks text into lines that fit a pixel width, preferring whitespace. */
public final class TextWrap {
    private static final int CACHE_LIMIT = 4096;
    private static final Map<Key, List<String>> CACHE = new HashMap<>();

    private TextWrap() {
    }

    public static List<String> wrap(String text, NVGFont font, float size, float maxWidth) {
        Key key = new Key(text, font, size, maxWidth);
        List<String> cached = CACHE.get(key);
        if (cached != null)
            return cached;

        List<String> lines = Collections.unmodifiableList(computeWrappedLines(text, font, size, maxWidth));
        if (CACHE.size() >= CACHE_LIMIT)
            CACHE.clear();
        CACHE.put(key, lines);
        return lines;
    }

    private static List<String> computeWrappedLines(String text, NVGFont font, float size, float maxWidth) {
        List<String> lines = new ArrayList<>();
        if (text == null || text.isEmpty()) {
            lines.add("");
            return lines;
        }

        String normalized = text.replace("\r\n", "\n").replace('\r', '\n');
        int index = 0;
        while (index <= normalized.length()) {
            int lineBreak = normalized.indexOf('\n', index);
            if (lineBreak < 0)
                lineBreak = normalized.length();
            wrapParagraph(normalized.substring(index, lineBreak), font, size, maxWidth, lines);
            if (lineBreak >= normalized.length())
                break;
            index = lineBreak + 1;
        }

        return lines.isEmpty() ? Collections.singletonList("") : lines;
    }

    public static void wrapParagraph(String paragraph, NVGFont font, float size, float maxWidth, List<String> lines) {
        if (paragraph.isEmpty()) {
            lines.add("");
            return;
        }
        if (font.getWidth(paragraph, size) <= maxWidth) {
            lines.add(paragraph);
            return;
        }

        int start = 0;
        while (start < paragraph.length()) {
            int end = findWrapEnd(paragraph, start, font, size, maxWidth);
            lines.add(paragraph.substring(start, end).strip());
            start = end;
            while (start < paragraph.length() && Character.isWhitespace(paragraph.charAt(start)))
                start++;
        }
    }

    private static int findWrapEnd(String text, int start, NVGFont font, float size, float maxWidth) {
        int bestFit = start + 1;
        int lastWhitespace = -1;

        for (int end = start + 1; end <= text.length(); end++) {
            if (font.getWidth(text.substring(start, end), size) > maxWidth)
                break;

            bestFit = end;
            if (Character.isWhitespace(text.charAt(end - 1)))
                lastWhitespace = end;
        }

        if (bestFit >= text.length())
            return text.length();
        if (lastWhitespace > start)
            return lastWhitespace;
        return bestFit;
    }

    private record Key(String text, NVGFont font, float size, float maxWidth) {
    }
}
