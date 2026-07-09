package com.lowtierchud.droneworks.content; // Places the flap bearing block entity in the Droneworks content package.

import com.simibubi.create.AllSoundEvents; // Reuses Create's contraption assemble/disassemble sounds.
import com.simibubi.create.content.contraptions.AbstractContraptionEntity; // Base type used to identify our attached contraption.
import com.simibubi.create.content.contraptions.AssemblyException; // Carries the "can't assemble" reasons Create raises.
import com.simibubi.create.content.contraptions.ControlledContraptionEntity; // The moving entity that holds the assembled sails/flaps.
import com.simibubi.create.content.contraptions.IDisplayAssemblyExceptions; // Lets goggles show why assembly failed.
import com.simibubi.create.content.contraptions.bearing.BearingBlock; // Parent block type; supplies the FACING property.
import com.simibubi.create.content.contraptions.bearing.BearingContraption; // Collects the blocks in front into a rotatable contraption.
import com.simibubi.create.content.contraptions.bearing.IBearingBlockEntity; // Interface Create's contraption system talks back to.
import com.simibubi.create.content.kinetics.base.KineticBlockEntity; // Base kinetic BE: consumes rotation from the network.
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour; // Base type for the scroll-value behaviour list.
import com.simibubi.create.foundation.blockEntity.behaviour.CenteredSideValueBoxTransform; // Positions the angle menu on chosen faces.
import com.simibubi.create.foundation.blockEntity.behaviour.scrollValue.ScrollValueBehaviour; // The in-world value box that sets the flap angle.
import java.util.List; // Used by addBehaviours.
import net.minecraft.core.BlockPos; // World coordinate type.
import net.minecraft.core.Direction; // Facing / side directions.
import net.minecraft.core.HolderLookup; // Registry access passed to read/write.
import net.minecraft.nbt.CompoundTag; // NBT save container.
import net.minecraft.network.chat.Component; // Text component for the menu label.
import net.minecraft.util.Mth; // Interpolation + clamp helpers.
import net.minecraft.world.level.block.entity.BlockEntityType; // BE type handle.
import net.minecraft.world.level.block.state.BlockState; // Block state accessor.

/**
 * Combines, in a single block, what Aeronautics flaps normally need four blocks for:
 * a clutch + gearshift (redstone-driven direction), a torsion spring (drive-to-a-set-angle-and-hold)
 * and a mechanical bearing (assemble the sails in front and rotate them).
 *
 * Layout: block sits horizontally. FACING = front (sails). FACING.getOpposite() = back (rotation source).
 * The two horizontal sides are redstone inputs; top/bottom host the angle menu.
 *
 * Control: needs kinetic power on the back to move at all. Right side powered -> deflect to +angle;
 * left side powered -> -angle; both or neither -> return to 0 (neutral). With no kinetic power the
 * current angle simply freezes. The *target* angle is set by the menu and never depends on rpm, but the
 * *travel speed* toward it scales with the input rpm (a slow shaft actuates the flap slowly).
 */
public class FlapBearingBlockEntity extends KineticBlockEntity implements IBearingBlockEntity, IDisplayAssemblyExceptions { // Consumer kinetic BE that owns a bearing contraption.

    public static final float STRESS_IMPACT = 4.0f; // Stress impact in SU per rpm; like a mechanical bearing the SU cost scales with the input rpm (impact × rpm).

    public ScrollValueBehaviour angleInput; // The top/bottom menu holding the target deflection in degrees.
    protected ControlledContraptionEntity movedContraption; // The assembled flaps, or null when idle.
    protected float angle; // Current deflection angle in degrees (server-authoritative).
    protected float prevAngle; // Previous-tick angle for smooth rendering.
    protected float syncedAngle; // Client-only: the last angle the server sent; the client eases toward it.
    protected boolean running; // True while a contraption is assembled.
    protected boolean assembleNextTick; // Queues an assemble on the next server tick.
    protected AssemblyException lastException; // Last assembly failure, shown via goggles.

    public FlapBearingBlockEntity(BlockPos pos, BlockState state) { // Two-arg constructor to match the project's BE registration.
        super(com.lowtierchud.droneworks.registry.DroneworksBlockEntities.FLAP_BEARING.get(), pos, state); // Supplies our own type.
        setLazyTickRate(3); // Re-sync the contraption a few times a second like Create's bearing.
    }

    @Override
    public void addBehaviours(List<BlockEntityBehaviour> behaviours) { // Registers in-world value boxes.
        super.addBehaviours(behaviours); // Keeps the kinetic base behaviours.
        angleInput = new ScrollValueBehaviour( // Builds the angle menu.
                Component.translatable("block.droneworks.flap_bearing.angle"), // Menu title.
                this, // Owning block entity.
                new CenteredSideValueBoxTransform((state, dir) -> dir.getAxis().isVertical())) // Only show it on the top and bottom faces.
                .between(1, 90); // Clamp the target deflection to a sensible flap range.
        angleInput.setValue(30); // Default deflection of 30 degrees.
        angleInput.withFormatter(value -> value + "°"); // Show the value with a degree sign.
        behaviours.add(angleInput); // Register the behaviour.
    }

    @Override
    public float calculateStressApplied() { // Reports this block as a fixed-cost consumer.
        this.lastStressApplied = STRESS_IMPACT; // Cache for the goggle tooltip.
        return STRESS_IMPACT; // Constant impact regardless of the assembled flaps.
    }

    @Override
    public void onSpeedChanged(float previousSpeed) { // Reacts to the back-shaft rotation turning on/off.
        super.onSpeedChanged(previousSpeed); // Keeps the kinetic bookkeeping.
        if (getSpeed() != 0 && !running) // When power first arrives and nothing is assembled...
            assembleNextTick = true; // ...queue an assembly. Losing power never auto-disassembles: the flaps just freeze.
    }

    @Override
    public void tick() { // Runs every game tick.
        super.tick(); // Advances the kinetic base.
        prevAngle = angle; // Remember last angle for interpolation.

        if (level.isClientSide) { // The client NEVER reads redstone or drives the angle itself.
            // Why: some redstone sources exist on the server only. Drive By Wire delivers its analog
            // signal through a virtual wire network injected into ServerLevel.getSignal, so ClientLevel
            // reads 0. If the client computed its own target it would fight the server and jitter. Instead
            // the client just eases toward the last angle the server synced.
            if (!running) // Nothing to show until assembled.
                return; // Bail.
            float diff = syncedAngle - angle; // Distance to the server's angle.
            if (Math.abs(diff) > 0.001f) { // If not already matched...
                float rate = Math.max(convertToAngular(Math.abs(getSpeed())), 2.0f); // Catch up at least 2°/tick.
                angle += Math.signum(diff) * Math.min(Math.abs(diff), rate); // Ease toward it.
            }
            applyRotation(); // Push onto the contraption.
            return; // Done on the client.
        }

        // ---- server side: authoritative ----
        if (assembleNextTick) { // Handle a queued assembly.
            assembleNextTick = false; // Consume the request.
            if (!running && getSpeed() != 0) // Only assemble when actually powered.
                assemble(); // Build the flap contraption.
        }

        if (!running) // Nothing to move until assembled.
            return; // Bail early.

        if (getSpeed() != 0) { // Only deflect while kinetically powered; otherwise hold ("frozen").
            float target = computeTargetAngle(); // Where the redstone says to go (rpm-independent).
            float diff = target - angle; // Remaining travel.
            if (Math.abs(diff) > 0.001f) { // If not already there...
                float ratePerTick = convertToAngular(Math.abs(getSpeed())); // Travel speed scales with the input rpm.
                float step = Math.min(Math.abs(diff), ratePerTick); // Don't overshoot the target.
                angle += Math.signum(diff) * step; // Advance toward the target.
            }
        }

        applyRotation(); // Push the current angle onto the contraption entity.
    }

    /**
     * Resolves the desired deflection from the two side redstone inputs and the menu angle.
     * The deflection scales with signal strength: each side contributes (strength / 15) of the max
     * angle, right positive and left negative. So with a 30° max, signal 5 = 10°, 10 = 20°, 15 = 30°.
     */
    private float computeTargetAngle() { // Analog, differential between the two sides.
        Direction facing = getBlockState().getValue(BearingBlock.FACING); // Front direction.
        int rightSignal = sideSignal(facing.getClockWise()); // Right side strength (0-15).
        int leftSignal = sideSignal(facing.getCounterClockWise()); // Left side strength (0-15).
        return angleInput.getValue() * (rightSignal - leftSignal) / 15.0f; // Proportional, right +, left -.
    }

    /**
     * Reads redstone strength (0-15) entering the given side. SERVER-ONLY (see tick(): Drive By Wire's
     * signal is injected into ServerLevel.getSignal and is absent on the client). Dual-convention read
     * mirrored from the Drone Core / tilting bearing: checks both faces and both weak ({@code getSignal})
     * and strong ({@code getDirectSignal}) power, so directly-adjacent directional sources like repeaters
     * are caught too, not just omnidirectional levers/dust. Kept strictly per-face (no broad neighbor
     * fallback) so the left and right inputs never bleed into each other.
     */
    private int sideSignal(Direction side) { // Directional analog redstone read (server only).
        BlockPos sourcePos = worldPosition.relative(side); // The block on that side.
        Direction faceTowardBearing = side.getOpposite(); // The source's face that points at us.
        int towardBearing = Math.max( // Signal the source aims into the bearing (directional emitters).
                level.getSignal(sourcePos, faceTowardBearing),
                level.getDirectSignal(sourcePos, faceTowardBearing));
        int fromBearingSide = Math.max( // Signal read the diode way (omnidirectional sources like levers/dust).
                level.getSignal(sourcePos, side),
                level.getDirectSignal(sourcePos, side));
        return Mth.clamp(Math.max(towardBearing, fromBearingSide), 0, 15); // Strongest reading, clamped.
    }

    /** Assembles the blocks in front into a rotatable flap contraption (mirrors the mechanical bearing). */
    public void assemble() { // Server-side build.
        if (!(level.getBlockState(worldPosition).getBlock() instanceof BearingBlock)) // Sanity: still our bearing block?
            return; // Abort otherwise.
        Direction direction = getBlockState().getValue(BearingBlock.FACING); // Front the flaps grow from.
        BearingContraption contraption = new BearingContraption(false, direction); // Non-windmill bearing contraption.

        try { // Assembly can throw on invalid structures.
            if (!contraption.assemble(level, worldPosition)) // Nothing valid in front.
                return; // Nothing to do.
            lastException = null; // Clear any previous failure.
        } catch (AssemblyException exception) { // Structure too big / invalid.
            lastException = exception; // Remember it for the tooltip.
            sendData(); // Sync so goggles can show it.
            return; // Abort.
        }

        contraption.removeBlocksFromWorld(level, BlockPos.ZERO); // Lift the flap blocks out of the world.
        movedContraption = ControlledContraptionEntity.create(level, this, contraption); // Spawn the moving entity.
        BlockPos anchor = worldPosition.relative(direction); // Front block position.
        movedContraption.setPos(anchor.getX(), anchor.getY(), anchor.getZ()); // Place the contraption at the front.
        movedContraption.setRotationAxis(direction.getAxis()); // Rotate about the facing axis.
        level.addFreshEntity(movedContraption); // Add it to the world.
        AllSoundEvents.CONTRAPTION_ASSEMBLE.playOnServer(level, worldPosition); // Play the assemble sound.

        running = true; // We are now assembled.
        angle = 0.0f; // Start at neutral.
        sendData(); // Sync to clients.
    }

    /** Returns the flaps to real blocks. */
    public void disassemble() { // Server-side teardown.
        if (!running && movedContraption == null) // Nothing assembled.
            return; // Nothing to do.
        angle = 0.0f; // Reset angle.
        if (movedContraption != null) { // If we have an entity...
            movedContraption.disassemble(); // ...place its blocks back.
            AllSoundEvents.CONTRAPTION_DISASSEMBLE.playOnServer(level, worldPosition); // Play the disassemble sound.
        }
        movedContraption = null; // Drop the reference.
        running = false; // No longer assembled.
        assembleNextTick = false; // Cancel any pending assembly.
        sendData(); // Sync to clients.
    }

    /** Pushes the current angle and rotation axis onto the contraption entity. */
    protected void applyRotation() { // Called every tick while running.
        if (movedContraption == null) // Nothing to rotate.
            return; // Bail.
        movedContraption.setAngle(angle); // Apply the deflection.
        BlockState state = getBlockState(); // Current state.
        if (state.hasProperty(BearingBlock.FACING)) // Keep the axis in sync.
            movedContraption.setRotationAxis(state.getValue(BearingBlock.FACING).getAxis()); // Rotate about facing.
    }

    @Override
    public void lazyTick() { // Runs every few ticks.
        super.lazyTick(); // Base behaviour.
        if (movedContraption != null && !level.isClientSide) // While assembled on the server...
            sendData(); // ...periodically re-sync so clients stay aligned.
    }

    @Override
    public void remove() { // Block being removed/unloaded.
        if (!level.isClientSide) // Server only.
            disassemble(); // Return the flaps to blocks so they aren't lost.
        super.remove(); // Continue removal.
    }

    @Override
    public void write(CompoundTag compound, HolderLookup.Provider registries, boolean clientPacket) { // Save/sync.
        compound.putBoolean("Running", running); // Persist assembled state.
        compound.putFloat("Angle", angle); // Persist the current angle.
        AssemblyException.write(compound, registries, lastException); // Persist any failure message.
        super.write(compound, registries, clientPacket); // Kinetic base data.
    }

    @Override
    protected void read(CompoundTag compound, HolderLookup.Provider registries, boolean clientPacket) { // Load/apply sync.
        if (wasMoved) { // If we are being read as part of a moving contraption...
            super.read(compound, registries, clientPacket); // ...only the kinetic base matters.
            return; // Skip our own state.
        }
        running = compound.getBoolean("Running"); // Restore assembled state.
        float incomingAngle = compound.getFloat("Angle"); // The server's authoritative angle.
        lastException = AssemblyException.read(compound, registries); // Restore any failure.
        super.read(compound, registries, clientPacket); // Kinetic base data.
        if (clientPacket) { // Live client sync: don't snap the angle, ease toward it (see tick()).
            syncedAngle = incomingAngle; // The easing target.
            if (!running || Math.abs(incomingAngle - angle) > 45.0f) // On load / big jumps / idle...
                angle = incomingAngle; // ...snap instead of a long visible catch-up.
            if (!running) // Idle -> drop any stale client contraption.
                movedContraption = null;
        } else { // Disk load or server-side read: authoritative.
            angle = incomingAngle; // Take the angle directly.
            syncedAngle = incomingAngle; // Keep them consistent.
        }
    }

    // ---- IBearingBlockEntity / IControlContraption ----

    @Override
    public float getInterpolatedAngle(float partialTicks) { // Smooth angle for rendering the flaps.
        if (movedContraption == null || movedContraption.isStalled() || !running) // When not freely moving...
            partialTicks = 0.0f; // ...don't extrapolate.
        return Mth.lerp(partialTicks, prevAngle, angle); // Interpolate between ticks.
    }

    @Override
    public boolean isWoodenTop() { // Bearing surface material flag.
        return false; // Metal bearing.
    }

    @Override
    public void setAngle(float forcedAngle) { // Lets Create force the angle (e.g. on load).
        angle = forcedAngle; // Apply directly.
    }

    @Override
    public void attach(ControlledContraptionEntity contraption) { // Called when a contraption entity binds to us (incl. on the client).
        BlockState state = getBlockState(); // Current state.
        if (!(contraption.getContraption() instanceof BearingContraption)) // Only accept bearing contraptions.
            return; // Ignore others.
        if (!state.hasProperty(BearingBlock.FACING)) // Need a facing to anchor.
            return; // Ignore if missing.
        movedContraption = contraption; // Bind it.
        setChanged(); // Mark dirty.
        BlockPos anchor = worldPosition.relative(state.getValue(BearingBlock.FACING)); // Front anchor.
        movedContraption.setPos(anchor.getX(), anchor.getY(), anchor.getZ()); // Position it.
        if (!level.isClientSide) { // On the server...
            running = true; // ...mark running.
            sendData(); // ...sync.
        }
    }

    @Override
    public void onStall() { // Contraption hit an obstacle.
        if (!level.isClientSide) // Server only.
            sendData(); // Re-sync the stalled state.
    }

    @Override
    public boolean isValid() { // Whether Create should keep talking to us.
        return !isRemoved(); // Valid until removed.
    }

    @Override
    public boolean isAttachedTo(AbstractContraptionEntity contraption) { // Ownership check.
        return movedContraption == contraption; // True for our contraption.
    }

    @Override
    public BlockPos getBlockPosition() { // Bearing position.
        return worldPosition; // Our position.
    }

    @Override
    public AssemblyException getLastAssemblyException() { // For goggle display.
        return lastException; // Last failure, if any.
    }

    /** Whether a flap contraption is currently assembled. */
    public boolean isRunning() { // Used by the block's right-click toggle.
        return running; // Assembled state.
    }
}
