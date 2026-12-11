package com.instrumentalist.krs.utils.render;

import com.instrumentalist.krs.utils.nanovg.NVGFonts;
import org.nvgu.NVGU;
import org.nvgu.util.Alignment;

import java.awt.Color;
import java.util.Locale;

public final class CoordinateDisplay {
    private static final String[] DIRECTIONS = {"NORTH", "SOUTH", "EAST", "WEST"};
    private static final String[] SEPARATORS = {", ", ", ", "", ", ", " ("};
    private static final int DIVIDER_INDEX = 2;
    private static final float DIVIDER_GAP = 15f;
    private static final float SLOT_GROW_SPEED = 10f;

    private static final NumberField[] FIELDS = {
            new NumberField(), new NumberField(), new NumberField(), new NumberField(), new NumberField()
    };

    private static float fontSize = -1f;
    private static float cellWidth;
    private static float dotWidth;
    private static float directionWidth;
    private static final float[] separatorWidths = new float[SEPARATORS.length];
    private static float closeParenWidth;

    private static String direction = "";
    private static long lastUpdateNanos;
    private static float width;

    private CoordinateDisplay() {
    }

    public static float update(double x, double y, double z, double netherX, double netherZ, String directionName, float size) {
        measure(size);

        long now = System.nanoTime();
        float deltaMs = lastUpdateNanos == 0L ? 0f : Math.min(100f, (now - lastUpdateNanos) / 1_000_000f);
        lastUpdateNanos = now;

        double[] values = {x, y, z, netherX, netherZ};
        float total = 0f;
        for (int i = 0; i < FIELDS.length; i++) {
            FIELDS[i].update(values[i], deltaMs);
            total += FIELDS[i].width() + separatorWidths[i];
        }
        direction = directionName;
        width = total + directionWidth + closeParenWidth;
        return width;
    }

    public static float width() {
        return width;
    }

    public static void render(float x, float y, float dividerTop, float dividerBottom) {
        float cursor = x;
        for (int i = 0; i < FIELDS.length; i++) {
            cursor = FIELDS[i].render(cursor, y);
            if (i == DIVIDER_INDEX) {
                float dividerX = cursor + DIVIDER_GAP / 2f;
                NVGU.INSTANCE.line(dividerX, dividerTop, dividerX, dividerBottom, 1f, NanoVGTheme.accent(60));
            } else {
                NVGFonts.INTER.drawText(SEPARATORS[i], cursor, y, fontSize, NanoVGTheme.ACCENT, Alignment.LEFT_TOP, true);
            }
            cursor += separatorWidths[i];
        }
        NVGFonts.INTER.drawText(direction, cursor, y, fontSize, NanoVGTheme.ACCENT, Alignment.LEFT_TOP, true);
        cursor += NVGFonts.INTER.getWidth(direction, fontSize);
        NVGFonts.INTER.drawText(")", cursor, y, fontSize, NanoVGTheme.ACCENT, Alignment.LEFT_TOP, true);
    }

    private static void measure(float size) {
        if (size == fontSize && cellWidth > 0f)
            return;

        fontSize = size;
        float widest = NVGFonts.INTER.getWidth("-", size);
        for (char c = '0'; c <= '9'; c++)
            widest = Math.max(widest, NVGFonts.INTER.getWidth(String.valueOf(c), size));
        cellWidth = widest;
        dotWidth = NVGFonts.INTER.getWidth(".", size);
        for (int i = 0; i < SEPARATORS.length; i++)
            separatorWidths[i] = i == DIVIDER_INDEX ? DIVIDER_GAP : NVGFonts.INTER.getWidth(SEPARATORS[i], size);
        closeParenWidth = NVGFonts.INTER.getWidth(")", size);
        float widestDirection = 0f;
        for (String name : DIRECTIONS)
            widestDirection = Math.max(widestDirection, NVGFonts.INTER.getWidth(name, size));
        directionWidth = widestDirection;
    }

    private static void drawCell(char c, float cellX, float y, float alpha) {
        if (alpha <= 0.004f)
            return;
        Color color = alpha >= 1f ? NanoVGTheme.ACCENT : NanoVGTheme.accent(Math.round(255f * alpha));
        NVGFonts.INTER.drawText(String.valueOf(c), cellX + cellWidth / 2f, y, fontSize, color, Alignment.CENTER_TOP, true);
    }

    private static final class NumberField {
        String integer = "";
        char decimal = '0';
        String fadingInteger = "";
        float shownSlots = -1f;

        void update(double value, float deltaMs) {
            String text = String.format(Locale.ROOT, "%.1f", value);
            int dot = text.indexOf('.');
            String next = text.substring(0, dot);
            decimal = text.charAt(dot + 1);

            if (next.length() < integer.length())
                fadingInteger = integer;
            else if (next.length() >= fadingInteger.length())
                fadingInteger = "";
            integer = next;

            if (shownSlots < 0f)
                shownSlots = integer.length();
            else if (shownSlots < integer.length())
                shownSlots = Math.min(integer.length(), shownSlots + SLOT_GROW_SPEED * deltaMs / 1000f);
            else
                shownSlots = Math.max(integer.length(), shownSlots - SLOT_GROW_SPEED * deltaMs / 1000f);
            if (shownSlots <= integer.length())
                fadingInteger = "";
        }

        float width() {
            return shownSlots * cellWidth + dotWidth + cellWidth;
        }

        float render(float x, float y) {
            float integerRight = x + shownSlots * cellWidth;
            for (int i = integer.length(); i < fadingInteger.length(); i++) {
                float alpha = Math.clamp(shownSlots - i, 0f, 1f);
                drawCell(fadingInteger.charAt(fadingInteger.length() - 1 - i), integerRight - (i + 1) * cellWidth, y, alpha);
            }
            for (int i = 0; i < integer.length(); i++) {
                float alpha = Math.clamp(shownSlots - i, 0f, 1f);
                drawCell(integer.charAt(integer.length() - 1 - i), integerRight - (i + 1) * cellWidth, y, alpha);
            }

            NVGFonts.INTER.drawText(".", integerRight, y, fontSize, NanoVGTheme.ACCENT, Alignment.LEFT_TOP, true);
            float cursor = integerRight + dotWidth;
            drawCell(decimal, cursor, y, 1f);
            return cursor + cellWidth;
        }
    }
}
