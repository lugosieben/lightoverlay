package net.lugo.lightoverlay;

import net.lugo.lightoverlay.config.ModConfig;
import net.lugo.lightoverlay.renderers.CarpetOverlayRenderer;
import net.lugo.lightoverlay.renderers.CrossOverlayRenderer;
import net.lugo.lightoverlay.renderers.MarkerOverlayRenderer;
import net.lugo.lightoverlay.renderers.NumberOverlayRenderer;
import net.lugo.lightoverlay.util.ColorHelper;
import net.lugo.lightoverlay.util.HudMessage;
import net.lugo.lightoverlay.util.OverlayChecker;
import net.lugo.lightoverlay.util.ReusableBlockData;
import net.lugo.overlaylib.Overlay;
import net.lugo.overlaylib.OverlayRenderer;
import net.lugo.overlaylib.managers.CachedOverlayManager;
import net.lugo.overlaylib.util.IrisFlickerFix;
import net.lugo.overlaylib.util.OverlayRendererBlockData;
import net.lugo.overlaylib.util.TextureSection;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.FarmlandBlock;

import java.awt.Color;

public class OverlayHandler {
    private static final Minecraft MC = Minecraft.getInstance();

    private static boolean isActive = false;
    private static Mode activeMode;
    private static Overlay overlay;

    public enum Mode {
        CROSS(false),
        CARPET(false),
        NUMBER(true),
        MARKER(false);

        public final boolean lightLevelSpecific;
        public OverlayRenderer renderer;
        public Overlay overlay;

        Mode(boolean lightLevelSpecific) {
            this.lightLevelSpecific = lightLevelSpecific;
        }

        public OverlayRenderer createRenderer() {
            return switch (this) {
                case CROSS -> new CrossOverlayRenderer();
                case CARPET -> new CarpetOverlayRenderer();
                case NUMBER -> new NumberOverlayRenderer();
                case MARKER -> new MarkerOverlayRenderer();
            };
        }

        public Component getDisplayName() {
            return Component.translatable("text.light-overlay.config.option.overlay_mode." + name().toLowerCase());
        }
    }

    private static final TextureSection.TextureSectionData lightLevelSpecificTextureSectionData = new TextureSection.TextureSectionData(16, 1);

    private static final CachedOverlayManager overlayManager = new CachedOverlayManager((blockPos -> {
        ReusableBlockData data = new ReusableBlockData(blockPos);
        OverlayChecker.CheckerResult checkerResult = OverlayChecker.shouldRenderOverlay(data);
        if (!checkerResult.shouldRender()) return OverlayRendererBlockData.NO_RENDER;
        //noinspection DataFlowIssue
        int blockLightLevel = MC.level.getBrightness(LightLayer.BLOCK, blockPos.above());
        int threshold = data.block() instanceof FarmlandBlock
                ? ModConfig.lightLevelThresholdFarmland
                : ModConfig.lightLevelThresholdForDimension(MC.level);
        if (blockLightLevel >= threshold && ModConfig.hideGreen) return OverlayRendererBlockData.NO_RENDER;
        Color color = ModConfig.nightOnlySpawnsYellow && MC.level.dimension().equals(Level.OVERWORLD)
                ? ColorHelper.getOverlayColorWithWarning(blockLightLevel, MC.level.getBrightness(LightLayer.SKY, blockPos.above()), threshold)
                : ColorHelper.getOverlayColor(blockLightLevel, threshold);

        TextureSection textureSection = activeMode.lightLevelSpecific ? new TextureSection(lightLevelSpecificTextureSectionData, blockLightLevel, 0) : TextureSection.SINGULAR;

        return new OverlayRendererBlockData(blockPos, color, checkerResult.yOffset(), textureSection);
    }));


    public static void init() {
        if (ModConfig.rendererMode == null) {
            LightOverlay.LOGGER.warn("rendererMode in config is null, resetting");
            ModConfig.rendererMode = ModConfig.Defaults.RENDERER_MODE;
            ModConfig.HANDLER.save();
        }
        switchMode(ModConfig.rendererMode);
        applyIrisFlickerConfig();
    }

    public static void applyIrisFlickerConfig() {
        IrisFlickerFix flickerFix = IrisFlickerFix.getInstance();
        flickerFix.setAnchorDistance(ModConfig.irisFlickerAnchorDistance);
        flickerFix.setAnchorOffset(ModConfig.irisFlickerAnchorOffset);
        flickerFix.setMaxOffset(ModConfig.irisFlickerMaxOffset);
    }
    public static void toggle() {
        setActive(!isActive);
        if (!ModConfig.showToggleNotifications) return;

        if (isActive) {
            HudMessage.show(Component.translatable("text.light-overlay.message.toggle.on"), ChatFormatting.GREEN);
            return;
        }
        HudMessage.show(Component.translatable("text.light-overlay.message.toggle.off"), ChatFormatting.RED);
    }

    public static void cycleMode() {
        Mode[] modes = Mode.values();
        Mode next = modes[(activeMode.ordinal() + 1) % modes.length];
        switchMode(next);
        HudMessage.show(Component.translatable("text.light-overlay.message.mode", next.getDisplayName()), ChatFormatting.YELLOW);
    }

    public static boolean isActive() {
        return isActive;
    }

    public static void setActive(boolean active) {
        isActive = active;
        if (overlay != null) {
            overlay.setActive(isActive);
        }
    }

    public static void switchMode(Mode mode) {
        ModConfig.rendererMode = mode;
        activeMode = mode;
        if (overlay != null) {
            overlay.setActive(false);
        }
        if (mode.renderer == null) {
            mode.renderer = mode.createRenderer();
        }
        if (mode.overlay == null) {
            mode.overlay = new Overlay(mode.renderer, ModConfig.chunkScanRange, ModConfig.chunkScanRangeVertical, overlayManager);
            mode.overlay.setRenderFilter(() -> ModConfig.showWhenPaused || !MC.isPaused());
        }
        overlay = mode.overlay;
        overlay.setActive(isActive);
        overlay.register();
    }

    public static void setChunkScanRadius(int radius) {
        overlay.setChunkScanRadius(radius);
    }
    public static void setChunkScanRadiusVertical(int radius) {
        overlay.setChunkScanRadiusVertical(radius);
    }
    public static void setMaxComputationsPerTick(int maxComputationsPerTick) {
        overlayManager.setMaxComputationsPerTick(maxComputationsPerTick);
    }

    public static void reconstructRenderers() {
        LightOverlay.LOGGER.info("Reconstructing renderers");
        if (overlay != null) {
            overlay.setActive(false);
        }
        overlay = null;
        for (Mode mode : Mode.values()) {
            mode.overlay = null;
            if (mode.renderer != null) {
                mode.renderer.close();
            }
            mode.renderer = mode.createRenderer();
        }
        overlayManager.clearAll();
        init();
    }

    public static void refresh(BlockPos pos) {
        overlayManager.refresh(pos);
    }
    public static void refresh(SectionPos section) {
        overlayManager.refresh(section);
    }
    public static void clearAll() {
        LightOverlay.LOGGER.info("Clearing all");
        overlayManager.clearAll();
    }
}
