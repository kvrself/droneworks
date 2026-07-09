package com.lowtierchud.droneworks.client;

import com.lowtierchud.droneworks.Droneworks;
import com.lowtierchud.droneworks.registry.DroneworksBlocks;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.TextColor;
import net.minecraft.world.item.Item;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

/**
 * Hold-Shift help tooltips for the Droneworks items. Text inside [brackets] renders white, the rest gray. When Shift is
 * not held, a dim "Hold [Shift] for info" hint is shown instead.
 */
@EventBusSubscriber(modid = Droneworks.MOD_ID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
public final class DroneworksTooltips {
    private static final String[] REMOTE = {
        "[Shift + R-click] a Commander Seat or Drone Camera",
        "It will link drone to this controller",
        "[R-click] again while holding to leave camera mode",
        "Only changes the camera view",
        "You cannot control the drone with it",
        "I recommend to use Tweaked Controllers"
    };
    private static final String[] PROPELLER = {
        "If it doesnt connected to network tilt to 8 sides",
        "Uses an analog redstone signal",
        "On a network, set the torque pair:",
        "CW  CCW",
        "CCW  CW",
        "Each blade has its own directional torque",
        "Without proper setting it will endlessly spin",
        "Or yaw turning wouldnt work",
        "You can connect more than 4 propellers"
    };
    private static final String[] CORE = {
        "Place anywhere on your drone",
        "X is the heading direction",
        "P for thrust (analog redstone)",
        "At a full redstone signal (15):",
        "S - stabilisation mode",
        "M - higher sensitivity mode"
    };
    private static final String[] CONTROLS = {
        "Each side maps to one axis:",
        "Yaw, pitch, and roll",
        "Uses an analog redstone signal"
    };
    private static final String[] BEARING = {
    	"Based on aeronautics propeller bearing",
        "Has same features as Drone Propeller", 
        "Tilt, connect, torque direction"
    };
    private static final String[] SEAT = {
        "Gives yaw-locked third-person camera with a HUD",
        "Can be connected to Drone Remote Controller"
    };
    private static final String[] CAMERA = {
		"Gives first-person camera with a HUD",
        "Link a Drone Remote Controller to it"
    };
    private static final String[] BLADE = {
        "Retextured windmill sail, nothing else"
    };

    private DroneworksTooltips() {
    }

    @SubscribeEvent
    public static void onTooltip(ItemTooltipEvent event) {
        String[] lines = linesFor(event.getItemStack().getItem());
        if (lines == null) {
            return;
        }
        List<Component> tooltip = event.getToolTip();
        if (Screen.hasShiftDown()) {
            for (String line : lines) {
                tooltip.add(colorize(line));
            }
        } else {
            tooltip.add(Component.literal("Hold ").withStyle(ChatFormatting.DARK_GRAY)
                    .append(Component.literal("[Shift]").withStyle(style -> style.withColor(TextColor.fromRgb(0x808080))))
                    .append(Component.literal(" for info").withStyle(ChatFormatting.DARK_GRAY)));
        }
    }

    private static String[] linesFor(Item item) {
        if (item == DroneworksBlocks.DRONE_REMOTE_CONTROL.get()) {
            return REMOTE;
        }
        if (item == DroneworksBlocks.DRONE_PROPELLER_ITEM.get()) {
            return PROPELLER;
        }
        if (item == DroneworksBlocks.DRONE_CORE_ITEM.get()) {
            return CORE;
        }
        if (item == DroneworksBlocks.DRONE_CONTROLS_ITEM.get()) {
            return CONTROLS;
        }
        if (item == DroneworksBlocks.TILTING_PROPELLER_BEARING_ITEM.get()) {
            return BEARING;
        }
        if (item == DroneworksBlocks.COMMANDER_SEAT_ITEM.get()) {
            return SEAT;
        }
        if (item == DroneworksBlocks.DRONE_CAMERA_ITEM.get()) {
            return CAMERA;
        }
        if (item == DroneworksBlocks.DRONE_BLADE_ITEM.get()) {
            return BLADE;
        }
        return null;
    }

    /** Renders text inside [brackets] white and everything else gray. */
    private static Component colorize(String line) {
        MutableComponent out = Component.empty();
        int i = 0;
        while (i < line.length()) {
            int open = line.indexOf('[', i);
            if (open < 0) {
                out.append(gray(line.substring(i)));
                break;
            }
            if (open > i) {
                out.append(gray(line.substring(i, open)));
            }
            int close = line.indexOf(']', open);
            if (close < 0) {
                out.append(gray(line.substring(open)));
                break;
            }
            out.append(Component.literal(line.substring(open, close + 1)).withStyle(ChatFormatting.WHITE));
            i = close + 1;
        }
        return out;
    }

    private static MutableComponent gray(String text) {
        return Component.literal(text).withStyle(ChatFormatting.GRAY);
    }
}
