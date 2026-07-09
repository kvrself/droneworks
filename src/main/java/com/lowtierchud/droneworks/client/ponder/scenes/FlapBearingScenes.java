package com.lowtierchud.droneworks.client.ponder.scenes; // Client-only Ponder storyboards.

import com.simibubi.create.foundation.ponder.CreateSceneBuilder; // Kinetics-aware wrapper around the ponder SceneBuilder.
import net.createmod.ponder.api.PonderPalette; // Named colours for outlines/text.
import net.createmod.ponder.api.element.ElementLink; // Handle to an independently-animated world section.
import net.createmod.ponder.api.element.WorldSectionElement; // The flap panel we tilt.
import net.createmod.ponder.api.scene.SceneBuilder; // Raw storyboard builder (wrapped below).
import net.createmod.ponder.api.scene.SceneBuildingUtil; // Selection/vector/grid helpers.
import net.minecraft.core.BlockPos; // Structure coordinates.
import net.minecraft.core.Direction; // Reveal directions.
import net.minecraft.world.phys.Vec3; // Centre-of-rotation point.

/**
 * Ponder scenes for the Flap Bearing. Plays on assets/droneworks/ponder/flap_bearing/intro.nbt.
 *
 * Structure layout (0-based, x=east, y=up, z=south) the .nbt must match:
 *   y=0: 5x5 base plate (x0-4, z0-4)
 *   y=1: shaft (2,1,1) -> bearing (2,1,2) facing SOUTH -> flap sails (1..3,1,3);
 *        lever (4,1,2) + redstone dust (3,1,2) into the bearing's right (+X) side.
 *
 * Note: in Ponder's fake level the bearing does not assemble a real contraption, so the flap panel is
 * shown as an independent section and tilted with rotateSection to illustrate the deflection.
 */
public final class FlapBearingScenes { // Flap bearing storyboards.

    private FlapBearingScenes() { // Utility class, no instances.
    }

    public static void intro(SceneBuilder builder, SceneBuildingUtil util) { // The flap_bearing/intro scene.
        CreateSceneBuilder scene = new CreateSceneBuilder(builder); // Wrap for kinetic-aware world()/effects().
        var world = scene.world(); // World instructions (reveal/rotate/redstone/kinetics).
        var overlay = scene.overlay(); // Text/keyframe overlays.
        var effects = scene.effects(); // Redstone/rotation indicators.
        var select = util.select(); // Block selections by position/region/layer.
        var vector = util.vector(); // World-space points for pointing text.

        BlockPos bearing = new BlockPos(2, 1, 2); // The flap bearing.
        BlockPos shaft = new BlockPos(2, 1, 1); // Rotation source feeding the back.
        BlockPos leverPos = new BlockPos(4, 1, 2); // Redstone lever on the right side.
        var lever = select.fromTo(leverPos, new BlockPos(3, 1, 2)); // Lever + dust reaching the bearing.
        var driveTrain = select.fromTo(shaft, bearing); // Shaft + bearing, spun together.

        scene.title("flap_bearing", "Controlling flaps with the Flap Bearing"); // Scene title.
        scene.configureBasePlate(0, 0, 5); // 5x5 base plate footprint.

        world.showSection(select.layer(0), Direction.UP); // Reveal the base plate.
        scene.idle(10); // Pause.

        world.showSection(select.position(shaft), Direction.SOUTH); // Reveal the shaft.
        scene.idle(4); // Pause.
        world.showSection(select.position(bearing), Direction.DOWN); // Reveal the bearing.
        scene.idle(6); // Pause.

        // The flap panel is shown independently so it can be tilted about the bearing's axis.
        ElementLink<WorldSectionElement> flap = world.showIndependentSection(select.fromTo(1, 1, 3, 3, 1, 3), Direction.DOWN); // Reveal sails.
        world.configureCenterOfRotation(flap, new Vec3(2.5, 1.5, 3.0)); // Hinge at the bearing's front, on its rotation (Z) axis.
        scene.idle(10); // Pause.

        overlay.showText(80) // Explain the front.
                .text("Sails placed in front of the Flap Bearing become a moving flap")
                .pointAt(vector.topOf(new BlockPos(2, 1, 3)))
                .placeNearTarget()
                .attachKeyFrame();
        scene.idle(90); // Let it read.

        world.modifyKineticSpeed(driveTrain, speed -> 32.0f); // Power the bearing from the back.
        effects.rotationSpeedIndicator(shaft); // Show it is now driven.
        overlay.showText(80) // Explain the power requirement.
                .text("Power it with Rotational Force from the back - the faster it spins, the more Stress it draws")
                .pointAt(vector.blockSurface(shaft, Direction.WEST))
                .placeNearTarget()
                .attachKeyFrame();
        scene.idle(90); // Let it read.

        world.showSection(lever, Direction.DOWN); // Reveal the redstone input.
        scene.idle(10); // Pause.
        world.toggleRedstonePower(lever); // Power the right side.
        effects.indicateRedstone(leverPos); // Flash the redstone.
        world.rotateSection(flap, 0, 0, 30, 20); // Tilt the flap toward the powered side.
        overlay.showText(90) // Explain the deflection.
                .text("A signal on a side deflects the flap that way, up to the angle set on the top or bottom")
                .pointAt(vector.topOf(new BlockPos(2, 1, 3)))
                .placeNearTarget()
                .attachKeyFrame();
        scene.idle(100); // Let it read.

        overlay.showText(90) // Explain the analog behaviour.
                .colored(PonderPalette.RED)
                .text("It is analog: signal strength / 15 x the maximum angle - so weaker signals mean smaller flaps")
                .pointAt(vector.blockSurface(leverPos, Direction.UP))
                .placeNearTarget()
                .attachKeyFrame();
        scene.idle(100); // Let it read.

        world.toggleRedstonePower(lever); // Cut the signal.
        effects.indicateRedstone(leverPos); // Flash the redstone.
        world.rotateSection(flap, 0, 0, -30, 20); // Flap returns to level.
        overlay.showText(80) // Explain the neutral return.
                .text("With no signal the flap returns to level; cut all power and it simply freezes in place")
                .pointAt(vector.topOf(new BlockPos(2, 1, 3)))
                .placeNearTarget()
                .attachKeyFrame();
        scene.idle(90); // Let it read.

        scene.markAsFinished(); // End of scene.
    }
}
