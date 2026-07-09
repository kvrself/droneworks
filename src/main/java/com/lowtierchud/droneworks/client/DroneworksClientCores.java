package com.lowtierchud.droneworks.client;

import com.lowtierchud.droneworks.content.DroneCoreBlockEntity;
import com.lowtierchud.droneworks.content.DroneworksAndesitePropellerBlockEntity;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import dev.ryanhcode.sable.sublevel.plot.LevelPlot;
import dev.ryanhcode.sable.sublevel.plot.PlotChunkHolder;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;

/** Client-side lookup of a drone's OWNER core on a Sable sub-level, shared by the camera, HUD and propeller sound. */
public final class DroneworksClientCores {
    private DroneworksClientCores() {
    }

    /**
     * The core that actually controls this sub-level: the one with the LOWEST packed position — the same deterministic
     * rule the server-side mixer uses to pick the single owner. (Taking the first core in chunk iteration order could
     * disagree with the mixer when a craft carries several cores, pointing the camera/HUD at the wrong facing.)
     * Returns null when the sub-level has no core.
     */
    public static DroneCoreBlockEntity findOwnerCore(ClientSubLevel subLevel) {
        LevelPlot plot = subLevel.getPlot();
        if (plot == null) {
            return null;
        }
        DroneCoreBlockEntity owner = null;
        for (PlotChunkHolder holder : plot.getLoadedChunks()) {
            LevelChunk chunk = holder.getChunk();
            if (chunk == null) {
                continue;
            }
            for (BlockEntity blockEntity : chunk.getBlockEntities().values()) {
                if (blockEntity instanceof DroneCoreBlockEntity core
                        && (owner == null || core.getBlockPos().asLong() < owner.getBlockPos().asLong())) {
                    owner = core;
                }
            }
        }
        return owner;
    }

    /** All Drone Propellers on a client sub-level (NOT tilting bearings). Used by the positional propeller sound. */
    public static List<DroneworksAndesitePropellerBlockEntity> findDronePropellers(ClientSubLevel subLevel) {
        List<DroneworksAndesitePropellerBlockEntity> propellers = new ArrayList<>();
        LevelPlot plot = subLevel.getPlot();
        if (plot == null) {
            return propellers;
        }
        for (PlotChunkHolder holder : plot.getLoadedChunks()) {
            LevelChunk chunk = holder.getChunk();
            if (chunk == null) {
                continue;
            }
            for (BlockEntity blockEntity : chunk.getBlockEntities().values()) {
                if (blockEntity instanceof DroneworksAndesitePropellerBlockEntity propeller) {
                    propellers.add(propeller);
                }
            }
        }
        return propellers;
    }
}
