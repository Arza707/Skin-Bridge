package dev.skinbridge.client;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public final class SkinBridgeSettingsScreen extends Screen {
    private static final List<String> SOURCES =
        List.of("CURRENT", "SKLAUNCHER", "TLAUNCHER", "ORIGINAL", "ELYBY", "LITTLESKIN");
    private static final int SKIN_TAB = 0;
    private static final int CAPE_TAB = 1;
    private static final int PRESET_TAB = 2;

    private final Screen parent;
    private final List<Button> presetRows = new ArrayList<>();
    private int selectedTab = SKIN_TAB;
    private int selectedPreset = -1;
    private int presetScrollOffset;
    private int visiblePresetCount;
    private int presetListTop;
    private int presetListHeight;
    private int presetListWidth;
    private int panelLeft;
    private int panelWidth;
    private int rowHeight;
    private int rowGap;
    private String pendingPresetName = "";
    private EditBox skinUsername;
    private EditBox capeUsername;
    private EditBox presetName;

    public SkinBridgeSettingsScreen(Screen parent) {
        super(Component.literal("SkinBridge Settings"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        SkinBridgeConfig config = SkinBridgeClient.config();
        panelWidth = Math.max(1, Math.min(360, width - 20));
        panelLeft = (width - panelWidth) / 2;

        int tabHeight = height < 210 ? 18 : 20;
        int tabY = height < 210 ? 25 : 32;
        int tabGap = 4;
        int tabWidth = Math.max(1, (panelWidth - tabGap * 2) / 3);
        addTab("Skin", SKIN_TAB, panelLeft, tabY, tabWidth, tabHeight);
        addTab("Cape", CAPE_TAB, panelLeft + tabWidth + tabGap, tabY, tabWidth, tabHeight);
        addTab("Presets", PRESET_TAB, panelLeft + (tabWidth + tabGap) * 2, tabY, tabWidth, tabHeight);

        int contentTop = height < 210 ? 50 : 58;
        int availableRowsHeight = Math.max(80, height - contentTop - 24);
        rowHeight = Math.max(16, Math.min(24, (availableRowsHeight - 12) / 5));
        rowGap = 3;

        if (selectedTab == SKIN_TAB) {
            initSkinTab(config, contentTop);
        } else if (selectedTab == CAPE_TAB) {
            initCapeTab(config, contentTop);
        } else {
            initPresetTab(config, contentTop);
        }
    }

    private void addTab(String label, int tab, int x, int y, int buttonWidth, int buttonHeight) {
        Component text = Component.literal((selectedTab == tab ? "> " : "") + label);
        addRenderableWidget(Button.builder(text, button -> {
            if (selectedTab != tab) {
                updateForm(SkinBridgeClient.config());
                selectedTab = tab;
                rebuildWidgets();
            }
        }).bounds(x, y, buttonWidth, buttonHeight).build());
    }

    private void initSkinTab(SkinBridgeConfig config, int top) {
        addRenderableWidget(Button.builder(sourceLabel("Skin source", config.skinSource), button -> {
            config.skinSource = nextSource(config.skinSource);
            button.setMessage(sourceLabel("Skin source", config.skinSource));
            SkinBridgeClient.saveConfig();
        }).bounds(panelLeft, top, panelWidth, rowHeight).build());

        skinUsername = addRenderableWidget(usernameBox(
            panelLeft,
            rowY(top, 1),
            panelWidth,
            rowHeight,
            "Username (blank = yours)",
            "Skin username",
            config.skinUsername
        ));
        skinUsername.setMaxLength(16);

        int halfWidth = (panelWidth - 4) / 2;
        addRenderableWidget(Button.builder(toggleLabel("Auto", config.autoApply), button -> {
            config.autoApply = !config.autoApply;
            button.setMessage(toggleLabel("Auto", config.autoApply));
            SkinBridgeClient.saveConfig();
        }).bounds(panelLeft, rowY(top, 2), halfWidth, rowHeight).build());
        addRenderableWidget(Button.builder(toggleLabel("Talkback", config.chatNotifications), button -> {
            config.chatNotifications = !config.chatNotifications;
            button.setMessage(toggleLabel("Talkback", config.chatNotifications));
            SkinBridgeClient.saveConfig();
        }).bounds(panelLeft + halfWidth + 4, rowY(top, 2), halfWidth, rowHeight).build());

        int actionGap = 3;
        int actionWidth = (panelWidth - actionGap * 2) / 3;
        addRenderableWidget(Button.builder(Component.literal("Apply"), button -> {
            updateForm(config);
            SkinBridgeClient.applyConfiguredSkin(false);
        }).bounds(panelLeft, rowY(top, 3), actionWidth, rowHeight).build());
        addRenderableWidget(Button.builder(Component.literal("Refresh"), button -> {
            updateForm(config);
            SkinBridgeClient.applyConfiguredSkin(true);
        }).bounds(panelLeft + actionWidth + actionGap, rowY(top, 3), actionWidth, rowHeight).build());
        addRenderableWidget(Button.builder(Component.literal("Reset to default"), button -> {
            SkinBridgeClient.resetSkinToDefault();
            rebuildWidgets();
        }
        ).bounds(panelLeft + (actionWidth + actionGap) * 2, rowY(top, 3), actionWidth, rowHeight).build());
        addDoneButton(rowY(top, 4));
    }

    private void initCapeTab(SkinBridgeConfig config, int top) {
        addRenderableWidget(Button.builder(sourceLabel("Cape source", config.capeSource), button -> {
            config.capeSource = nextSource(config.capeSource);
            button.setMessage(sourceLabel("Cape source", config.capeSource));
            SkinBridgeClient.saveConfig();
        }).bounds(panelLeft, top, panelWidth, rowHeight).build());

        capeUsername = addRenderableWidget(usernameBox(
            panelLeft,
            rowY(top, 1),
            panelWidth,
            rowHeight,
            "Username (blank = yours)",
            "Cape username",
            config.capeUsername
        ));
        capeUsername.setMaxLength(16);

        addRenderableWidget(Button.builder(toggleLabel("Use cape", config.capeEnabled), button -> {
            config.capeEnabled = !config.capeEnabled;
            button.setMessage(toggleLabel("Use cape", config.capeEnabled));
            SkinBridgeClient.saveConfig();
        }).bounds(panelLeft, rowY(top, 2), panelWidth, rowHeight).build());

        int actionGap = 3;
        int actionWidth = (panelWidth - actionGap * 2) / 3;
        addRenderableWidget(Button.builder(Component.literal("Apply"), button -> {
            updateForm(config);
            SkinBridgeClient.applyConfiguredCape(false);
        }).bounds(panelLeft, rowY(top, 3), actionWidth, rowHeight).build());
        addRenderableWidget(Button.builder(Component.literal("Refresh"), button -> {
            updateForm(config);
            SkinBridgeClient.applyConfiguredCape(true);
        }).bounds(panelLeft + actionWidth + actionGap, rowY(top, 3), actionWidth, rowHeight).build());
        addRenderableWidget(Button.builder(Component.literal("Reset"), button -> {
            SkinBridgeClient.applyCapeReset();
            rebuildWidgets();
        }
        ).bounds(panelLeft + (actionWidth + actionGap) * 2, rowY(top, 3), actionWidth, rowHeight).build());
        addDoneButton(rowY(top, 4));
    }

    private void initPresetTab(SkinBridgeConfig config, int top) {
        int addGap = 4;
        int addButtonWidth = Math.min(72, Math.max(48, panelWidth / 4));
        int nameWidth = panelWidth - addButtonWidth - addGap;
        presetName = addRenderableWidget(new EditBox(
            font,
            panelLeft,
            top,
            nameWidth,
            rowHeight,
            Component.literal("Preset name")
        ));
        presetName.setMaxLength(24);
        presetName.setHint(Component.literal("Name this setup"));
        presetName.setValue(pendingPresetName);
        addRenderableWidget(Button.builder(Component.literal("Add"), button -> {
            updateForm(config);
            String name = presetName.getValue().trim();
            if (name.isEmpty()) {
                SkinBridgeClient.showMessage("Enter a preset name first.");
                return;
            }
            addPreset(config, name);
        }).bounds(panelLeft + nameWidth + addGap, top, addButtonWidth, rowHeight).build());

        int slotHeight = rowHeight + rowGap;
        presetListTop = top + slotHeight;
        int actionsAndDoneHeight = slotHeight * 2;
        visiblePresetCount = Math.max(1, (height - 10 - presetListTop - actionsAndDoneHeight) / slotHeight);
        visiblePresetCount = Math.min(10, visiblePresetCount);
        presetListHeight = visiblePresetCount * slotHeight - rowGap;
        boolean needsScrollbar = config.presets.size() > visiblePresetCount;
        presetListWidth = panelWidth - (needsScrollbar ? 10 : 0);
        int maxOffset = Math.max(0, config.presets.size() - visiblePresetCount);
        presetScrollOffset = Math.min(presetScrollOffset, maxOffset);
        if (config.presets.isEmpty()) {
            selectedPreset = -1;
        } else if (selectedPreset < 0 || selectedPreset >= config.presets.size()) {
            selectedPreset = 0;
        }

        presetRows.clear();
        if (config.presets.isEmpty()) {
            Button emptyRow = Button.builder(Component.literal("No presets yet"), button -> {})
                .bounds(panelLeft, presetListTop, presetListWidth, rowHeight)
                .build();
            emptyRow.active = false;
            presetRows.add(addRenderableWidget(emptyRow));
        } else {
            int end = Math.min(config.presets.size(), presetScrollOffset + visiblePresetCount);
            for (int index = presetScrollOffset; index < end; index++) {
                final int presetIndex = index;
                Button row = Button.builder(presetRowLabel(config.presets.get(index), index), button -> {
                    selectedPreset = presetIndex;
                    updatePresetRowLabels(config);
                }).bounds(panelLeft, presetListTop + (index - presetScrollOffset) * slotHeight, presetListWidth, rowHeight).build();
                presetRows.add(addRenderableWidget(row));
            }
        }

        int actionsY = presetListTop + visiblePresetCount * slotHeight;
        int actionGap = 4;
        int actionWidth = (panelWidth - actionGap) / 2;
        Button applyButton = addRenderableWidget(Button.builder(Component.literal("Apply"), button -> {
            if (selectedPreset < 0) {
                SkinBridgeClient.showMessage("Add a preset before applying one.");
                return;
            }
            applyPreset(config.presets.get(selectedPreset));
        }).bounds(panelLeft, actionsY, actionWidth, rowHeight).build());
        Button deleteButton = addRenderableWidget(Button.builder(Component.literal("Delete"), button -> {
            if (selectedPreset < 0) {
                SkinBridgeClient.showMessage("Select a preset before deleting it.");
                return;
            }
            config.presets.remove(selectedPreset);
            selectedPreset = config.presets.isEmpty() ? -1 : Math.min(selectedPreset, config.presets.size() - 1);
            presetScrollOffset = Math.min(presetScrollOffset, Math.max(0, config.presets.size() - visiblePresetCount));
            SkinBridgeClient.saveConfig();
            rebuildWidgets();
        }).bounds(panelLeft + actionWidth + actionGap, actionsY, actionWidth, rowHeight).build());
        boolean hasSelection = selectedPreset >= 0;
        applyButton.active = hasSelection;
        deleteButton.active = hasSelection;

        addDoneButton(actionsY + slotHeight);
    }

    private void addPreset(SkinBridgeConfig config, String name) {
        config.presets.removeIf(preset -> preset.name.equalsIgnoreCase(name));
        config.presets.add(0, new SkinBridgeConfig.Preset(
            name,
            config.skinSource,
            config.skinUsername,
            config.capeSource,
            config.capeUsername,
            config.capeEnabled
        ));
        if (config.presets.size() > 10) {
            config.presets.remove(config.presets.size() - 1);
        }
        selectedPreset = 0;
        presetScrollOffset = 0;
        pendingPresetName = "";
        SkinBridgeClient.saveConfig();
        rebuildWidgets();
    }

    private void updatePresetRowLabels(SkinBridgeConfig config) {
        for (int row = 0; row < presetRows.size(); row++) {
            int index = presetScrollOffset + row;
            if (index < config.presets.size()) {
                presetRows.get(row).setMessage(presetRowLabel(config.presets.get(index), index));
            }
        }
    }

    private Component presetRowLabel(SkinBridgeConfig.Preset preset, int index) {
        return Component.literal((index == selectedPreset ? "> " : "") + preset.name);
    }

    private EditBox usernameBox(int x, int y, int boxWidth, int boxHeight, String hint, String label, String value) {
        EditBox box = addRenderableWidget(new EditBox(font, x, y, boxWidth, boxHeight, Component.literal(label)));
        box.setMaxLength(24);
        box.setHint(Component.literal(hint));
        box.setValue(value == null ? "" : value);
        return box;
    }

    private int rowY(int top, int row) {
        return top + row * (rowHeight + rowGap);
    }

    private void addDoneButton(int y) {
        addRenderableWidget(Button.builder(Component.literal("Done"), button -> onClose())
            .bounds(panelLeft, y, panelWidth, rowHeight).build());
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        if (selectedTab != PRESET_TAB || mouseX < panelLeft || mouseX > panelLeft + panelWidth
            || mouseY < presetListTop || mouseY > presetListTop + visiblePresetCount * (rowHeight + rowGap)) {
            return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
        }
        SkinBridgeConfig config = SkinBridgeClient.config();
        int maxOffset = Math.max(0, config.presets.size() - visiblePresetCount);
        int direction = verticalAmount < 0 ? 1 : -1;
        int nextOffset = Math.max(0, Math.min(maxOffset, presetScrollOffset + direction));
        if (nextOffset != presetScrollOffset) {
            if (presetName != null) {
                pendingPresetName = presetName.getValue();
            }
            presetScrollOffset = nextOffset;
            rebuildWidgets();
        }
        return true;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
        if (selectedTab != PRESET_TAB || presetListWidth == panelWidth) {
            return;
        }

        SkinBridgeConfig config = SkinBridgeClient.config();
        int maxOffset = Math.max(1, config.presets.size() - visiblePresetCount);
        int trackX = panelLeft + panelWidth - 5;
        int thumbHeight = Math.max(8, presetListHeight * visiblePresetCount / config.presets.size());
        int thumbTravel = presetListHeight - thumbHeight;
        int thumbY = presetListTop + thumbTravel * presetScrollOffset / maxOffset;
        graphics.fill(trackX, presetListTop, trackX + 4, presetListTop + presetListHeight, 0xFF303030);
        graphics.fill(trackX, thumbY, trackX + 4, thumbY + thumbHeight, 0xFFB0B0B0);
    }

    @Override
    public void onClose() {
        updateForm(SkinBridgeClient.config());
        SkinBridgeClient.saveConfig();
        minecraft.setScreenAndShow(parent);
    }

    private void updateForm(SkinBridgeConfig config) {
        if (skinUsername != null) {
            config.skinUsername = skinUsername.getValue().trim();
        }
        if (capeUsername != null) {
            config.capeUsername = capeUsername.getValue().trim();
        }
        if (presetName != null) {
            pendingPresetName = presetName.getValue();
        }
        SkinBridgeClient.saveConfig();
    }

    private void applyPreset(SkinBridgeConfig.Preset preset) {
        SkinBridgeConfig config = SkinBridgeClient.config();
        config.skinSource = preset.skinSource;
        config.skinUsername = preset.skinUsername;
        config.capeSource = preset.capeSource;
        config.capeUsername = preset.capeUsername;
        config.capeEnabled = preset.capeEnabled;
        SkinBridgeClient.saveConfig();
        SkinBridgeClient.applyConfiguredSkin(false);
        SkinBridgeClient.applyConfiguredCape(false);
    }

    private static String nextSource(String current) {
        int index = SOURCES.indexOf(current);
        return SOURCES.get((index + 1) % SOURCES.size());
    }

    private static Component sourceLabel(String label, String source) {
        return Component.literal(label + ": " + switch (source) {
            case "CURRENT" -> "Current client";
            case "SKLAUNCHER" -> "SKlauncher";
            case "TLAUNCHER" -> "TLauncher";
            case "ORIGINAL" -> "Minecraft";
            case "ELYBY" -> "Ely.by";
            case "LITTLESKIN" -> "LittleSkin";
            default -> "Current client";
        });
    }

    private static Component toggleLabel(String label, boolean enabled) {
        return Component.literal(label + ": " + (enabled ? "On" : "Off"));
    }
}
