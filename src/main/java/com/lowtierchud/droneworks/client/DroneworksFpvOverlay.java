package com.lowtierchud.droneworks.client;

import com.lowtierchud.droneworks.Droneworks;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderGuiEvent;

/**
 * VHS / analog "FPV goggles" overlay over the drone remote feed: colour static, faint scanlines, an occasional thin
 * coloured tracking glitch, and a vignette. The static scales with {@link DroneworksRemoteView#signalInterference()}
 * (a stronger baseline grain that intensifies into heavy noise as the drone nears the remote range limit). The
 * poorer-resolution pixelation is a separate post-process shader loaded by {@link DroneworksRemoteView}.
 */
@EventBusSubscriber(modid = Droneworks.MOD_ID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
public final class DroneworksFpvOverlay {
    private static final ResourceLocation NOISE =
            ResourceLocation.fromNamespaceAndPath(Droneworks.MOD_ID, "textures/misc/vhs_noise.png");
    private static final int TEX = 512;    // noise texture size
    private static final int WINDOW = 256; // sampled window; a random offset each frame animates the static
    private static final RandomSource RANDOM = RandomSource.create();

    /** Analog glitch tints (cyan / magenta / lime / amber / blue) — RGB, no alpha. */
    private static final int[] GLITCH_COLORS = {0x33E0FF, 0xFF33CC, 0x88FF33, 0xFFAA22, 0x5599FF};
    /** Fraction of the remote range past which the blinking LOW SIGNAL warning appears. */
    private static final float LOW_SIGNAL_AT = 0.6f;

    private static long nextGlitchAt = 0L;
    private static long glitchStart = 0L;
    private static long glitchDuration = 0L;
    private static int glitchThickness = 3;
    private static int glitchColor = GLITCH_COLORS[0];

    private DroneworksFpvOverlay() {
    }

    @SubscribeEvent
    public static void onRenderGui(RenderGuiEvent.Post event) {
        if (!DroneworksRemoteView.fpvActive()) {
            return;
        }
        GuiGraphics graphics = event.getGuiGraphics();
        int w = graphics.guiWidth();
        int h = graphics.guiHeight();
        float intensity = DroneworksRemoteView.signalInterference();
        long now = System.currentTimeMillis();
        scheduleGlitch(now);

        RenderSystem.enableBlend();
        drawStatic(graphics, w, h, intensity);
        drawScanlines(graphics, w, h);
        if (now < glitchStart + glitchDuration) {
            drawGlitchBand(graphics, w, h, now);
        }
        drawVignette(graphics, w, h, intensity);
        graphics.setColor(1.0f, 1.0f, 1.0f, 1.0f);
        drawLowSignal(graphics, w, h, DroneworksRemoteView.signalProximity(), now);
    }

    /** Blinking red "LOW SIGNAL" warning, lower-centre, once the drone nears the remote range limit. */
    private static void drawLowSignal(GuiGraphics graphics, int w, int h, float proximity, long now) {
        if (proximity < LOW_SIGNAL_AT || (now / 400L) % 2L != 0L) {
            return; // only near the limit, and blinking ~1.25 Hz
        }
        Font font = Minecraft.getInstance().font;
        String text = "LOW SIGNAL";
        float scale = 1.7f;
        int y = h / 2 + Math.max(28, h / 8); // below the centre crosshair
        graphics.pose().pushPose();
        graphics.pose().translate(w / 2.0, y, 0.0);
        graphics.pose().scale(scale, scale, 1.0f);
        graphics.drawString(font, text, -font.width(text) / 2, 0, 0xFFFF3030, true);
        graphics.pose().popPose();
    }

    /** Start a fresh glitch when the timer elapses; the next one lands 5–10 s later. */
    private static void scheduleGlitch(long now) {
        if (nextGlitchAt == 0L) {
            nextGlitchAt = now + 3000L;
        }
        if (now >= nextGlitchAt) {
            glitchStart = now;
            glitchDuration = 300L + RANDOM.nextInt(500);          // 0.3–0.8 s pass
            glitchThickness = 2 + RANDOM.nextInt(4);              // 2–5 px thin
            glitchColor = GLITCH_COLORS[RANDOM.nextInt(GLITCH_COLORS.length)];
            nextGlitchAt = now + 5000L + RANDOM.nextInt(5000);    // 5–10 s until the next
        }
    }

    private static void drawStatic(GuiGraphics graphics, int w, int h, float intensity) {
        int ox = RANDOM.nextInt(TEX - WINDOW);
        int oy = RANDOM.nextInt(TEX - WINDOW);
        graphics.setColor(1.0f, 1.0f, 1.0f, intensity);
        graphics.blit(NOISE, 0, 0, w, h, (float) ox, (float) oy, WINDOW, WINDOW, TEX, TEX);
        graphics.setColor(1.0f, 1.0f, 1.0f, 1.0f);
    }

    private static void drawScanlines(GuiGraphics graphics, int w, int h) {
        int color = 0x14000000; // faint dark line every third row
        for (int y = 0; y < h; y += 3) {
            graphics.fill(0, y, w, y + 1, color);
        }
    }

    private static void drawGlitchBand(GuiGraphics graphics, int w, int h, long now) {
        float progress = (now - glitchStart) / (float) glitchDuration;
        int span = h + glitchThickness;
        int y = (int) (progress * span) - glitchThickness;
        float r = ((glitchColor >> 16) & 0xFF) / 255.0f;
        float g = ((glitchColor >> 8) & 0xFF) / 255.0f;
        float b = (glitchColor & 0xFF) / 255.0f;
        // 5% opacity coloured noise band
        int ox = RANDOM.nextInt(TEX - WINDOW);
        int oy = RANDOM.nextInt(TEX - glitchThickness);
        graphics.setColor(r, g, b, 0.05f);
        graphics.blit(NOISE, 0, y, w, glitchThickness, (float) ox, (float) oy, WINDOW, glitchThickness, TEX, TEX);
        graphics.setColor(1.0f, 1.0f, 1.0f, 1.0f);
        graphics.fill(0, y, w, y + 1, (0x0D << 24) | (glitchColor & 0xFFFFFF)); // faint coloured leading line
    }

    private static void drawVignette(GuiGraphics graphics, int w, int h, float intensity) {
        int edge = Math.max(24, Math.min(w, h) / 5);
        int dark = (int) (0x10 + 0x55 * intensity) << 24; // darker corners as the signal degrades
        int clear = 0x00000000;
        graphics.fillGradient(0, 0, w, edge, dark, clear);     // top
        graphics.fillGradient(0, h - edge, w, h, clear, dark); // bottom
    }
}
