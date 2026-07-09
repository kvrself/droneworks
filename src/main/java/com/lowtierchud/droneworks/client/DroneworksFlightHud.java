package com.lowtierchud.droneworks.client;

import com.lowtierchud.droneworks.Droneworks;
import com.lowtierchud.droneworks.content.DroneCoreBlock;
import com.lowtierchud.droneworks.content.DroneCoreBlockEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.companion.math.BoundingBox3dc;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import org.joml.Vector3d;

/**
 * War-Thunder-style flight HUD shown while seated in the Commander Seat. Telemetry is gathered once per client tick
 * ({@link #onClientTick}) from the rider's Sable sub-level and drawn each frame ({@link #onRenderGui}):
 * <ul>
 *   <li>Centre: a "W" wings symbol that banks with the craft's roll, plus a fixed-length yaw arrow pointing in the
 *       horizontal direction the craft is actually moving relative to its heading (the camera looks along the heading).</li>
 *   <li>Right: altitude above ground (lowest point of the sub-level raycast down to the terrain) on a ladder, and the
 *       vertical speed.</li>
 *   <li>Left: thrust (top-face redstone), commanded RPM, and ground speed.</li>
 * </ul>
 * Velocity isn't exposed by Sable client-side, so it's derived from the sub-level bounds-centre delta per tick.
 */
@EventBusSubscriber(modid = Droneworks.MOD_ID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
public final class DroneworksFlightHud {
    private static final int HUD_COLOR = 0xFF34FF34;
    private static final int HUD_DIM = 0xFF1FA81F;
    private static final double VELOCITY_SMOOTHING = 0.25d;
    private static final double ARROW_LENGTH = 42.0d;
    private static final double MIN_ARROW_SPEED = 0.5d; // m/s; below this the yaw direction is too jittery to show
    private static final float ARROWHEAD_SIZE = 6.0f;
    private static final float ARROWHEAD_DEPTH = (float) (ARROWHEAD_SIZE * Math.cos(Math.toRadians(30.0d)));
    private static final int VSPEED_RANGE = 20;          // m/s shown each way on the vertical-speed ruler
    private static final int VSPEED_PIXELS_PER_MS = 3;   // ruler spacing per 1 m/s

    // Telemetry, refreshed each client tick; rendered each frame.
    private static boolean hudValid;
    private static double altitudeAgl = Double.NaN;
    private static double verticalSpeedMps;
    private static double speedKmh;
    private static int thrustSignal; // ACTUAL thrust percent (0-100, 0 when props stalled/overstressed), synced from the core
    private static Vector3d smoothedVelocity;
    private static Vector3d craftRight = new Vector3d(1.0d, 0.0d, 0.0d);
    private static Vector3d craftForward = new Vector3d(0.0d, 0.0d, 1.0d);
    private static double rollRadians; // craft bank angle, positive = right wing up
    private static Vector3d lastCenter;

    private DroneworksFlightHud() {
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        if (player == null) {
            hudValid = false;
            lastCenter = null;
            smoothedVelocity = null;
            return;
        }
        // The observed craft: the one the player is seated on (commander seat), else the one watched remotely.
        // (The commander camera is "active" during remote sessions too, so check the actual seat ride first.)
        ClientSubLevel clientSubLevel = null;
        Entity vehicle = player.getVehicle();
        if (DroneworksCommanderCamera.isActive() && vehicle != null
                && Sable.HELPER.getContaining(player.level(), vehicle.position()) instanceof ClientSubLevel seated) {
            clientSubLevel = seated;
        }
        if (clientSubLevel == null && DroneworksRemoteView.isActive()) {
            clientSubLevel = DroneworksRemoteView.getObservedSubLevel();
        }
        if (clientSubLevel == null) {
            hudValid = false;
            lastCenter = null;
            smoothedVelocity = null;
            return;
        }

        Level level = player.level();
        BoundingBox3dc bounds = clientSubLevel.boundingBox();
        Vector3d center = bounds.center();

        // Velocity from the bounds-centre delta (blocks/tick -> m/s), low-pass smoothed.
        if (lastCenter != null) {
            Vector3d raw = new Vector3d(center).sub(lastCenter).mul(20.0d);
            if (smoothedVelocity == null) {
                smoothedVelocity = new Vector3d(raw);
            } else {
                smoothedVelocity.lerp(raw, VELOCITY_SMOOTHING);
            }
        }
        if (lastCenter == null) {
            lastCenter = new Vector3d(center);
        } else {
            lastCenter.set(center);
        }
        Vector3d velocity = smoothedVelocity != null ? smoothedVelocity : new Vector3d();
        verticalSpeedMps = velocity.y;
        speedKmh = Math.sqrt(velocity.x * velocity.x + velocity.z * velocity.z) * 3.6d;

        // Craft right axis (horizontal), for splitting velocity into lateral drift vs forward.
        DroneCoreBlockEntity core = DroneworksClientCores.findOwnerCore(clientSubLevel);
        Direction coreFacing = core != null ? core.getBlockState().getValue(DroneCoreBlock.FACING) : null;
        Vector3d localForward = coreFacing != null
                ? new Vector3d(coreFacing.getStepX(), 0.0d, coreFacing.getStepZ())
                : new Vector3d(0.0d, 0.0d, 1.0d);
        Vector3d forward = clientSubLevel.renderPose().orientation().transform(localForward);
        forward.y = 0.0d;
        if (forward.lengthSquared() > 1.0e-6d) {
            forward.normalize();
        } else {
            forward.set(0.0d, 0.0d, 1.0d);
        }
        craftRight = new Vector3d(-forward.z, 0.0d, forward.x);
        craftForward = new Vector3d(forward);

        // Roll: bank angle of the craft about its forward axis, as seen looking along the heading.
        // Take the craft's body-local right axis, rotate it by the full orientation (which carries roll),
        // and measure how far it has tilted off the horizontal screen-right axis.
        Vector3d localRight = coreFacing != null
                ? new Vector3d(-coreFacing.getStepZ(), 0.0d, coreFacing.getStepX())
                : new Vector3d(1.0d, 0.0d, 0.0d);
        Vector3d rightWorld = clientSubLevel.renderPose().orientation().transform(localRight);
        rollRadians = Math.atan2(rightWorld.y, rightWorld.dot(craftRight));

        // Altitude above ground: from the lowest point of the craft, straight down to the terrain.
        Vec3 from = new Vec3(center.x, bounds.minY() + 0.05d, center.z);
        Vec3 to = new Vec3(center.x, bounds.minY() - 1024.0d, center.z);
        BlockHitResult hit = level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        altitudeAgl = hit.getType() != HitResult.Type.MISS ? bounds.minY() - hit.getLocation().y : Double.NaN;

        // Thrust = the throttle redstone into the core, mapped 0-15 -> 0-100% (the commanded input, not applied thrust).
        thrustSignal = core != null ? Math.round(core.getTopRedstoneSignal() / 15.0f * 100.0f) : 0;

        hudValid = true;
    }

    @SubscribeEvent
    public static void onRenderGui(RenderGuiEvent.Post event) {
        if (!hudValid) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        Font font = minecraft.font;
        GuiGraphics graphics = event.getGuiGraphics();
        int cx = graphics.guiWidth() / 2;
        int cy = graphics.guiHeight() / 2;

        // Roll indicator: a "W" wings symbol at centre that banks with the craft.
        drawW(graphics, cx, cy, rollRadians, HUD_COLOR);

        // Fixed horizon reference dashes either side of centre.
        drawLine(graphics, cx - 26, cy, cx - 15, cy, HUD_DIM);
        drawLine(graphics, cx + 15, cy, cx + 26, cy, HUD_DIM);

        // Yaw arrow: ALWAYS a fixed length, pointing in the horizontal direction the craft is actually moving
        // relative to its heading (straight up = travelling along the nose, tilts left/right as it yaws/drifts).
        Vector3d velocity = smoothedVelocity != null ? smoothedVelocity : new Vector3d();
        double forwardSpeed = velocity.dot(craftForward);
        double lateralSpeed = velocity.dot(craftRight);
        if (Math.sqrt(forwardSpeed * forwardSpeed + lateralSpeed * lateralSpeed) > MIN_ARROW_SPEED) {
            double yaw = Math.atan2(lateralSpeed, forwardSpeed);
            float dirX = (float) Math.sin(yaw);
            float dirY = (float) -Math.cos(yaw); // straight up when moving along the nose
            float tipX = cx + dirX * (float) ARROW_LENGTH;
            float tipY = cy + dirY * (float) ARROW_LENGTH;
            // Shaft stops at the base of the arrowhead so it doesn't poke through the tip.
            drawLine(graphics, cx, cy, tipX - dirX * ARROWHEAD_DEPTH, tipY - dirY * ARROWHEAD_DEPTH, HUD_COLOR);
            drawArrowhead(graphics, cx, cy, tipX, tipY, HUD_COLOR);
        }

        // Left telemetry block.
        int lx = cx - 165;
        int ly = cy - 10;
        graphics.drawString(font, String.format("THR %d%%", thrustSignal), lx, ly, HUD_COLOR);
        graphics.drawString(font, String.format("SPD %.0f km/h", speedKmh), lx, ly + 12, HUD_COLOR);

        // Vertical-speed ruler: bars (1 m/s each, 20 up + 20 below; zero and every-5th drawn longer). Altitude sits just
        // to its LEFT; a triangle pointer + speed number slide together with vertical speed (pinned to +-VSPEED_RANGE).
        int vx = cx + 120;
        for (int i = -VSPEED_RANGE; i <= VSPEED_RANGE; i++) {
            int by = cy - i * VSPEED_PIXELS_PER_MS;
            int len = (i == 0 || i % 5 == 0) ? 8 : 4;
            drawLine(graphics, vx, by, vx + len, by, i == 0 ? HUD_COLOR : HUD_DIM);
        }

        // Altitude, right-aligned just to the left of the ruler.
        String altText = Double.isNaN(altitudeAgl) ? "-- m" : String.format("%.0f m", altitudeAgl);
        graphics.drawString(font, altText, vx - 8 - font.width(altText), cy - 4, HUD_COLOR);

        // Sliding triangle pointer + speed number (move together).
        double vsClamped = Math.max(-VSPEED_RANGE, Math.min(VSPEED_RANGE, verticalSpeedMps));
        int vsy = cy - (int) Math.round(vsClamped * VSPEED_PIXELS_PER_MS);
        int triTip = vx + 12;
        drawLeftTriangle(graphics, triTip, vsy, 4, HUD_COLOR);
        graphics.drawString(font, String.format("%+.1f m/s", verticalSpeedMps), triTip + 9, vsy - 4, HUD_COLOR);
    }

    // Small filled triangle whose apex points LEFT (toward the ruler) at (tipX, tipY); widens to the right by `size`.
    private static void drawLeftTriangle(GuiGraphics graphics, int tipX, int tipY, int size, int color) {
        for (int dy = -size; dy <= size; dy++) {
            graphics.fill(tipX + Math.abs(dy), tipY + dy, tipX + size + 1, tipY + dy + 1, color);
        }
    }

    // Draws a "W" wings symbol centred at (cx,cy), banked by the given roll angle (positive = right wing up).
    private static void drawW(GuiGraphics graphics, float cx, float cy, double roll, int color) {
        // Polyline in local coords (x right, y up): top-left, valley, mid-peak, valley, top-right.
        float[][] pts = {{-9.0f, 2.0f}, {-4.0f, -3.0f}, {0.0f, 1.0f}, {4.0f, -3.0f}, {9.0f, 2.0f}};
        float cos = (float) Math.cos(roll);
        float sin = (float) Math.sin(roll);
        float prevX = 0.0f;
        float prevY = 0.0f;
        for (int i = 0; i < pts.length; i++) {
            float lx = pts[i][0];
            float ly = pts[i][1];
            float sx = cx + lx * cos - ly * sin;
            float sy = cy - (lx * sin + ly * cos); // screen y is down, so negate the rotated up component
            if (i > 0) {
                drawLine(graphics, prevX, prevY, sx, sy, color);
            }
            prevX = sx;
            prevY = sy;
        }
    }

    // Draws a "^" arrowhead at (tipX,tipY) pointing away from (fromX,fromY) — two legs angled back along the arrow.
    private static void drawArrowhead(GuiGraphics graphics, float fromX, float fromY, float tipX, float tipY, int color) {
        double dx = tipX - fromX;
        double dy = tipY - fromY;
        double length = Math.sqrt(dx * dx + dy * dy);
        if (length < 1.0d) {
            return;
        }
        dx /= length;
        dy /= length;
        double size = ARROWHEAD_SIZE;
        double angle = Math.toRadians(30.0d);
        double cos = Math.cos(angle);
        double sin = Math.sin(angle);
        double bx = -dx; // back along the arrow
        double by = -dy;
        drawLine(graphics, tipX, tipY,
                (float) (tipX + (bx * cos - by * sin) * size), (float) (tipY + (bx * sin + by * cos) * size), color);
        drawLine(graphics, tipX, tipY,
                (float) (tipX + (bx * cos + by * sin) * size), (float) (tipY + (-bx * sin + by * cos) * size), color);
    }

    // Draws a 1px line of any angle by rotating an axis-aligned fill via the gui pose.
    private static void drawLine(GuiGraphics graphics, float x1, float y1, float x2, float y2, int color) {
        float dx = x2 - x1;
        float dy = y2 - y1;
        float length = (float) Math.sqrt(dx * dx + dy * dy);
        if (length < 0.5f) {
            return;
        }
        PoseStack pose = graphics.pose();
        pose.pushPose();
        pose.translate(x1, y1, 0.0f);
        pose.mulPose(Axis.ZP.rotation((float) Math.atan2(dy, dx)));
        pose.translate(0.0f, -0.5f, 0.0f); // centre the 1px thickness on the line axis
        graphics.fill(0, 0, Math.round(length), 1, color);
        pose.popPose();
    }

}
