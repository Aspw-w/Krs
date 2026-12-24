package com.instrumentalist.krs.hacks.features.render.hud;

import com.instrumentalist.krs.events.features.KeyboardEvent;
import com.instrumentalist.krs.hacks.Module;
import com.instrumentalist.krs.hacks.ModuleCategory;
import com.instrumentalist.krs.hacks.ModuleManager;
import com.instrumentalist.krs.utils.input.Keys;
import com.instrumentalist.krs.utils.nanovg.NVGFonts;
import com.instrumentalist.krs.utils.nanovg.NanoVGManager;
import com.instrumentalist.krs.utils.render.NanoVGTheme;
import com.instrumentalist.krs.utils.value.*;
import org.jetbrains.annotations.Nullable;
import org.nvgu.NVGU;
import org.nvgu.util.Alignment;
import org.nvgu.util.NVGFont;

import java.awt.Color;
import java.util.*;

/** Keyboard-driven module menu drawn by the Interface module. */
public final class TabGui {
    private static final float FONT_SIZE = 15f;

    private final List<ModuleCategory> categoryBuffer = new ArrayList<>();
    private final List<Module> moduleBuffer = new ArrayList<>();
    private int categoryIndex;
    private int moduleIndex;
    private boolean expanded;
    private float expandAnimation;
    private float moduleSelectionY = Float.NaN;
    private List<Module> visibleModules = Collections.emptyList();

    public void update(float deltaSpeed, float y) {
        prepareCategories();
        visibleModules = Collections.emptyList();
        ModuleCategory selectedCategory = selectedCategory(categoryBuffer);
        if (selectedCategory != null && (expanded || expandAnimation > 0.01f))
            visibleModules = prepareModules(selectedCategory);
        updateAnimations(deltaSpeed, y, categoryBuffer, visibleModules);
    }

    public void hide() {
        expandAnimation = 0f;
        moduleSelectionY = Float.NaN;
    }

    public void reset() {
        categoryBuffer.clear();
        moduleBuffer.clear();
        expanded = false;
        hide();
    }

    public void onKey(KeyboardEvent event) {
        List<ModuleCategory> categories = prepareCategories();
        if (categories.isEmpty())
            return;

        ModuleCategory selectedCategory = selectedCategory(categories);
        List<Module> modules = prepareModules(selectedCategory);

        switch (event.key) {
            case Keys.KEY_UP -> {
                if (expanded && !modules.isEmpty()) {
                    moduleIndex = moveIndex(moduleIndex, -1, modules.size());
                } else {
                    categoryIndex = moveIndex(categoryIndex, -1, categories.size());
                    moduleIndex = 0;
                }
            }
            case Keys.KEY_DOWN -> {
                if (expanded && !modules.isEmpty()) {
                    moduleIndex = moveIndex(moduleIndex, 1, modules.size());
                } else {
                    categoryIndex = moveIndex(categoryIndex, 1, categories.size());
                    moduleIndex = 0;
                }
            }
            case Keys.KEY_RIGHT -> {
                if (!expanded) {
                    expanded = true;
                    moduleIndex = clampIndex(moduleIndex, modules.size());
                } else if (event.action == Keys.PRESS && !modules.isEmpty()) {
                    modules.get(moduleIndex).toggleByUser();
                }
            }
            case Keys.KEY_LEFT -> {
                if (expanded)
                    expanded = false;
            }
        }
    }

    private List<ModuleCategory> prepareCategories() {
        categoryBuffer.clear();
        for (ModuleCategory category : ModuleCategory.values()) {
            if (category != ModuleCategory.Dev && hasModules(category))
                categoryBuffer.add(category);
        }

        categoryIndex = clampIndex(categoryIndex, categoryBuffer.size());
        if (categoryBuffer.isEmpty()) {
            moduleIndex = 0;
            expanded = false;
        }
        return categoryBuffer;
    }

    private List<Module> prepareModules(@Nullable ModuleCategory category) {
        moduleBuffer.clear();
        if (category == null) {
            moduleIndex = 0;
            return moduleBuffer;
        }

        for (Module module : ModuleManager.modules) {
            if (module.moduleCategory == category)
                moduleBuffer.add(module);
        }

        moduleIndex = clampIndex(moduleIndex, moduleBuffer.size());
        return moduleBuffer;
    }

    @Nullable
    private ModuleCategory selectedCategory(List<ModuleCategory> categories) {
        if (categories.isEmpty())
            return null;

        categoryIndex = clampIndex(categoryIndex, categories.size());
        return categories.get(categoryIndex);
    }

    private int clampIndex(int index, int size) {
        if (size <= 0)
            return 0;

        return Math.max(0, Math.min(index, size - 1));
    }

    private int moveIndex(int index, int amount, int size) {
        if (size <= 0)
            return 0;

        int next = (index + amount) % size;
        return next < 0 ? next + size : next;
    }

    public static boolean isArrowKey(int key) {
        return key == Keys.KEY_UP
                || key == Keys.KEY_DOWN
                || key == Keys.KEY_LEFT
                || key == Keys.KEY_RIGHT;
    }

    private void updateAnimations(float deltaSpeed, float y, List<ModuleCategory> categories, List<Module> modules) {
        expandAnimation = NanoVGTheme.approach(expandAnimation, expanded && !modules.isEmpty() ? 1f : 0f, deltaSpeed);

        if (categories.isEmpty()) {
            moduleSelectionY = Float.NaN;
            return;
        }

        if (modules.isEmpty()) {
            moduleSelectionY = Float.NaN;
            return;
        }

        float moduleHeight = getVisiblePanelHeight(modules.size(), y);
        int firstModule = getFirstVisibleModuleIndex(modules.size(), moduleHeight);
        float targetModuleSelectionY = y + 6f + (moduleIndex - firstModule) * 22f;
        moduleSelectionY = Float.isNaN(moduleSelectionY)
                ? targetModuleSelectionY
                : NanoVGTheme.approach(moduleSelectionY, targetModuleSelectionY, deltaSpeed);
    }

    private static float easeProgress(float progress) {
        progress = Math.clamp(progress, 0f, 1f);
        return progress * progress * (3f - 2f * progress);
    }

    public void renderEffects(NVGU vg, float x, float y) {
        List<ModuleCategory> categories = categoryBuffer;
        List<Module> modules = visibleModules;
        if (categories.isEmpty())
            return;

        float categoryWidth = getCategoryPanelWidth(categories);
        float categoryHeight = getCategoryListHeight(categories.size());
        float expandProgress = easeProgress(expandAnimation);

        NanoVGTheme.renderPanelEffects(vg, x, y, categoryWidth, categoryHeight, NanoVGTheme.RADIUS_HUD, 1f);

        if (expandProgress > 0.01f && !modules.isEmpty()) {
            float moduleX = x + categoryWidth + 6f;
            float moduleWidth = getModulePanelWidth(modules) * expandProgress;
            float moduleHeight = getVisiblePanelHeight(modules.size(), y);

            NanoVGTheme.renderPanelEffects(vg, moduleX, y, moduleWidth, moduleHeight, NanoVGTheme.RADIUS_HUD, expandProgress);
        }
    }

    public void renderBody(NVGU vg, float x, float y) {
        List<ModuleCategory> categories = categoryBuffer;
        List<Module> modules = visibleModules;
        if (categories.isEmpty())
            return;

        float categoryWidth = getCategoryPanelWidth(categories);
        float categoryHeight = getCategoryListHeight(categories.size());
        float expandProgress = easeProgress(expandAnimation);

        NanoVGTheme.renderPanel(vg, x, y, categoryWidth, categoryHeight, NanoVGTheme.RADIUS_HUD, 1f);

        for (int i = 0, n = categories.size(); i < n; i++) {
            ModuleCategory category = categories.get(i);
            float rowY = y + 6f + i * 22f;
            boolean selected = i == categoryIndex;
            Color categoryColor = selected ? NanoVGTheme.TEXT : NanoVGTheme.MUTED;
            NVGFont categoryFont = selected ? NVGFonts.INTER_SEMIBOLD : NVGFonts.INTER;
            categoryFont.drawText(category.name(), x + 12f, rowY + 3f, FONT_SIZE, categoryColor, Alignment.LEFT_TOP, true);
        }

        if (expandProgress > 0.01f && !modules.isEmpty()) {
            renderModulePanel(vg, modules, x + categoryWidth + 6f, y);
        }
    }

    private void renderModulePanel(NVGU vg, List<Module> modules, float x, float y) {
        float width = getModulePanelWidth(modules);
        float height = getVisiblePanelHeight(modules.size(), y);
        int visibleRows = getVisibleRows(modules.size(), height);
        int firstModule = getFirstVisibleModuleIndex(modules.size(), height);
        float expandProgress = easeProgress(expandAnimation);
        float visibleWidth = width * expandProgress;

        vg.pushScissor(x, y, visibleWidth, height);
        vg.globalAlpha(expandProgress, () -> {
            NanoVGTheme.renderPanel(vg, x, y, width, height, NanoVGTheme.RADIUS_HUD, 1f);

            int lastModule = Math.min(modules.size(), firstModule + visibleRows);
            if (!Float.isNaN(moduleSelectionY)) {
                renderSelectionMark(vg, x, moduleSelectionY, width);
            }

            for (int i = firstModule; i < lastModule; i++) {
                Module module = modules.get(i);
                float rowY = y + 6f + (i - firstModule) * 22f;
                NVGFont moduleFont = module.tempEnabled ? NVGFonts.INTER_MEDIUM : NVGFonts.INTER;
                moduleFont.drawText(module.moduleName, x + 12f, rowY + 3f, FONT_SIZE, module.tempEnabled ? NanoVGTheme.TEXT : NanoVGTheme.MUTED, Alignment.LEFT_TOP, true);
            }

            if (modules.size() > visibleRows) {
                float trackY = y + 10f;
                float trackHeight = height - 16f;
                float thumbHeight = Math.max(12f, trackHeight * visibleRows / modules.size());
                float thumbY = trackY + (trackHeight - thumbHeight) * firstModule / (modules.size() - visibleRows);
                vg.roundedRectangle(x + width - 4f, thumbY, 2f, thumbHeight, 1f, NanoVGTheme.scrollbarThumb(150));
            }
        });
        vg.popScissor();
    }

    private static void renderSelectionMark(NVGU vg, float x, float y, float width) {
        vg.roundedRectangle(x + 6f, y + 4f, 2f, 14f, 1f, new Color(255, 255, 255, 220));
    }

    private float getCategoryPanelWidth(List<ModuleCategory> categories) {
        float width = 72f;
        for (ModuleCategory category : categories) {
            width = Math.max(width, NVGFonts.INTER_SEMIBOLD.getWidth(category.name(), FONT_SIZE) + 24f);
        }
        return width;
    }

    private float getModulePanelWidth(List<Module> modules) {
        float width = 72f;
        for (Module module : modules) {
            width = Math.max(width, NVGFonts.INTER_MEDIUM.getWidth(module.moduleName, FONT_SIZE) + 24f);
        }
        return width;
    }

    private static float getVisiblePanelHeight(int rowCount, float y) {
        if (rowCount <= 0)
            return 0f;

        float panelHeight = getPanelHeight(rowCount);
        float availableHeight = NanoVGManager.getScaledScreenHeight() - y - 12f;
        return Math.min(panelHeight, Math.max(getPanelHeight(1), availableHeight));
    }

    private static int getVisibleRows(int rowCount, float panelHeight) {
        int visibleRows = (int) ((panelHeight - 14f) / 22f);
        return Math.max(1, Math.min(rowCount, visibleRows));
    }

    private int getFirstVisibleModuleIndex(int moduleCount, float panelHeight) {
        int visibleRows = getVisibleRows(moduleCount, panelHeight);
        if (moduleCount <= visibleRows)
            return 0;

        int first = moduleIndex - visibleRows / 2;
        return Math.max(0, Math.min(first, moduleCount - visibleRows));
    }

    public static float getCategoryPanelHeight() {
        int categoryCount = getCategoryCount();
        return categoryCount <= 0 ? 0f : getCategoryListHeight(categoryCount);
    }

    private static float getCategoryListHeight(int rowCount) {
        return 8f + rowCount * 22f + 6f;
    }

    private static float getPanelHeight(int rowCount) {
        return getCategoryListHeight(rowCount);
    }

    private static int getCategoryCount() {
        int count = 0;
        for (ModuleCategory category : ModuleCategory.values()) {
            if (category != ModuleCategory.Dev && hasModules(category))
                count++;
        }
        return count;
    }

    private static boolean hasModules(ModuleCategory category) {
        for (Module module : ModuleManager.modules) {
            if (module.moduleCategory == category)
                return true;
        }
        return false;
    }
}
