# Droneworks Project Memory

## Project
- Workspace: `/home/uzzer/droneworks`
- Mod id: `droneworks`
- Minecraft/NeoForge target: Minecraft `1.21.1`, NeoForge `21.1.228`
- Main dependency stack: Create `6.0.10-280`, Aeronautics `1.2.1`, Sable `1.2.1`, Sable Companion `1.6.0`
- Build command used for verification: `./gradlew clean build`

## Current Blocks And Items
- `droneworks:drone_propeller`
  - Uses Aeronautics andesite propeller model/renderer.
  - Java class names still use `DroneworksAndesitePropeller...` because it wraps the Aeronautics andesite propeller.
  - Public name is `Drone Propeller`.
- `droneworks:drone_core`
  - Control block of a drone (no longer has to be at the geometric centre — see Side control mapping, arm origin = propeller centroid). Has a horizontal front face (model only).
  - Redstone inputs: top = throttle (analog), bottom = stabilization/leveling toggle (`15` enables), RIGHT face (`FACING.getClockWise()`) = flip/acro mode toggle (`15` enables open-loop control — see Side control mapping).
  - Pitch/roll/yaw are NOT read here anymore; they come from the Drone Controls block.
  - Explicitly does not emit redstone and is not a redstone conductor.
- `droneworks:drone_controls`
  - Pilot-input block with a horizontal front face (FACING).
  - Six analog redstone inputs in the controller's facing frame (REMAPPED 2026-07-02 to match the user's face
    texture; block-relative, "front" = the FACING side):
    - front − back = ROLL (front = roll right, back = roll left)
    - right − left = PITCH (right = pitch forward/nose-down, left = pitch back)
    - down − up = YAW (top = yaw right, bottom = yaw left; yaw>0 = CCW turn through the reaction chain — if
      mirrored in game, swap the UP/DOWN terms in `sample()`)
  - Uses the same strict per-face read as the core (no `getBestNeighborSignal` fallback) so axes don't bleed.
  - Block entity has no ticker; the owning core pulls a fresh `ControlInput` via `sample()` each core tick.
- `droneworks:tilting_propeller_bearing` (added 2026-07-02)
  - Subclasses Aeronautics' `PropellerBearingBlock`/`PropellerBearingBlockEntity` (big rotor bearing that assembles a
    sail/blade contraption and thrusts along its facing). Independent of the drone core/controls system.
  - THRUST VECTORING: analog redstone on any side pulls the thrust vector toward that side (same scheme/math as the
    unlinked Drone Propeller's redstone tilt: signal-weighted side sum ⊥ facing, up to 60°). Implemented by overriding
    `sable$physicsTick` — the Sable `BlockEntitySubLevelPropellerActor` interface DEFAULT thrusts along
    `getBlockDirection()`; our override calls the inherited `applyForces(subLevel, tiltedVec, dt)` instead. Tilt
    synced in write/read.
  - SPIN-DIRECTION OPTION (2026-07-02, drone-prop semantics; REWORKED after a stutter bug): the inherited scroll
    option (ThrustDirection RIGHT/LEFT_HANDED) no longer reverses lift. `getDirectionIndependentSpeed()` reimplemented
    WITHOUT the option flip (lift constant: `facingAxisStep * getClampedRotationRate() * 3.3333333`); reaction torque
    uses `getRotationSpeed() * getSpinSign()`. VISUAL flip is RENDER-ONLY in the mixin (TAIL injection counter-rotates
    by −2×`getAngle(pt)` about the facing axis at the plate pivot, composing INSIDE the entity transform → net −angle,
    no tilt-axis wobble). DO NOT flip `getAngularSpeed()` — the server's authoritative angle + slowdown controller
    keep stock direction and the periodic sync snapped the rotor back every second ("struggles, stops every second",
    user-reported). `getSpinSign()` (public) = option value 1 → -1 else +1.
  - HEAD SPIN FLIP (2026-07-02, "second part goes opposite way"): the block's own rotating head is drawn by
    `PropellerBearingRenderer`/`PropellerBearingVisual` reading `getInterpolatedAngle(pt)` — overridden to multiply by
    spinSign (pure read-side flip, angle field advances stock, nothing fights sync). Guard: `stockAngleForLogic` flag
    makes `startDisassemblySlowdown()` (which seeds the slowdown controller from the same method) see the STOCK
    angle. The contraption entity's `getAngle` uses its own synced fields in normal operation (so the mixin's −2θ
    counter-rotation stays needed for the blades) and only reads `getInterpolatedAngle` during disassembly slowdown.
  - TILT NOW DRIVEN THROUGH THE ENTITY'S PUBLIC `tiltQuat` (replaces the tilt half of the mixin):
    `pushTiltToContraption()` in the BE tick (BOTH sides; tilt fields client-synced) sets
    `previousTiltQuat=tiltQuat; tiltQuat=rotation(tiltAngle, tiltAxis)` on `getMovedContraption()`. The entity slerps
    them for rendering AND applies the quat in `applyRotation`/`reverseRotation`, so contraption actor/collision math
    follows the tilt too — more consistent than the old render-only mixin tilt. (`tiltQuat` exists on
    `PropellerBearingContraptionEntity` for the gyro bearing; plain bearings leave it identity.)
  - SHARED-VECTOR GOTCHA (bug fixed 2026-07-02, "doesn't tilt"): the base bearing shares ONE mutable Vector3d between
    the BE field `thrustDirection` and the particle behaviour (live REFERENCE stored once in the ctor); the particle
    position sampler reads the FIELD directly, and `contraptionInitialize()` RESETS the field to the raw facing on
    assembly. The tilt must therefore MUTATE the shared vector in place (`thrustDirection.set(tilted)`) and re-apply
    after `contraptionInitialize` — calling `behavior.setThrustDirection(newVec)` breaks the shared reference and the
    visuals never tilt. NOTE: Sable thrust (sable$physicsTick) only runs ON A SUB-LEVEL; in the normal world the only
    visible tilt evidence is the airflow particles.
  - REACTION TORQUE (rescaled 2026-07-02 — the flat per-RPM factor was imperceptible): angular-velocity delta about
    the pose-transformed TILTED rotor axis (`getTiltedThrustDirection()`, NOT the raw facing — the rendered disc leans
    tiltrotor-style, so its spin axis and counter-torque lean with the steering; changed on user question),
    `-rotorSpeed * totalSailPower^1.5 * REACTION_RATE_PER_SAIL_RPM(5e-4) * dt` — follows the bearing's own thrust
    formula (`getThrust() = configThrust * sailPower^1.5 * speed`), so more sails = more counter-torque. Gated on
    sails > 0 and not overstressed. Sign unverified in game — flip if the craft rotates WITH the rotor.
  - VISUAL CONTRAPTION TILT (2026-07-02, the project's first active mixins): `PropellerBearingContraptionEntityMixin`
    injects at HEAD of `applyLocalTransforms` ON THE AERONAUTICS `PropellerBearingContraptionEntity` — NOT on Create's
    `ControlledContraptionEntity`: the Aeronautics entity fully OVERRIDES that method, so a parent-class injection
    never runs for bearings (first attempt failed exactly this way). `ControlledContraptionEntityAccessor` exposes the
    parent's protected `controllerPos` (a subclass-target mixin cannot @Shadow an inherited field). If the controller
    BE is a `TiltingPropellerBearingBlockEntity`, rotate the pose by the synced tilt at HEAD (tilt wraps the spin →
    blades spin about the tilted axis, swashplate look); pivot mirrors the spin's own = block centre − 0.75×facing
    (the mounting plate). BOTH render paths call this method (vanilla `ContraptionMatrices.setup` AND Flywheel
    `ContraptionVisual.beginFrame` — verified in bytecode). Render-only; collision stays axis-aligned. Mixin infra:
    `droneworks.mixins.json` (package `com.lowtierchud.droneworks.mixin`, JAVA_21, client list, NO refmap) +
    `[[mixins]]` in the mods.toml template. BE getters `getTiltAngleDegrees()/getTiltAxisX/Y/Z()` feed it.
  - COMPILE NOTE: `PropellerBearingBlock` implements an interface from the `simulated` mod (Aeronautics dep) →
    build.gradle adds `dev.simulated_team.simulated` compileOnly fileTree from the gradle cache.
  - Wiring: renderer reuses Aeronautics' `PropellerBearingRenderer` (raw-cast in `DroneworksClientEvents`,
    `castBearingRenderer`); blockstate/item model point at `aeronautics:block/propeller_bearing/*` models; the block
    does NOT override `getBlockEntityClass` (IBE generics can't narrow; parent class instanceof works), only
    `getBlockEntityType`.
  - FLYWHEEL VISUAL IS MANDATORY (bug 2026-07-02: bearing rendered with NO rotating head): with the Flywheel backend
    on, Create kinetic BERs skip vanilla rendering and an instancing VISUAL must draw the moving parts. Registered in
    `DroneworksClientEvents.onClientSetup` via `SimpleBlockEntityVisualizer.builder(TYPE).factory(
    PropellerBearingVisual::new).apply()` (reuses Aeronautics' visual; FMLClientSetupEvent timing — registries are
    complete, and visualizers unlike PartialModels don't need ctor-time registration). Any future Create-kinetic-derived
    block we add needs BOTH a BER and a Flywheel visual.
- LINK STATE MUST SYNC TO THE CLIENT (bug 2026-07-02: props flipped to IGNORE kept visually spinning while any other
  prop stayed connected): the client picks its blade visual by `linkedCore` (linked → thrust-driven spin from the
  core's effective %, unlinked → shaft-driven). The unlink in `tick()` and the link in `setCoreControl` now call
  `setChanged()+sendData()` on TRANSITIONS only (link change / unlink). Physics were always correct; only the stale
  client link made disconnected blades follow the core telemetry.
- AUTO-CONNECT OPTION (2026-07-02, on the Drone Propeller AND the Tilting Propeller Bearing): shared enum
  `AutoConnectMode` (CONNECT = I_CONFIRM, IGNORE = I_DISABLE; label key `droneworks.auto_connect`), a second Create
  scroll menu. DEFAULT = CONNECT (value 0 = first constant, also what legacy NBT reads). Set to IGNORE: the core skips
  the block entirely — props are excluded from the mixer (and self-unlink in tick() so redstone tilt returns);
  bearings stay standalone.
- TWO SCROLL MENUS ON ONE BE NEED DISTINCT BehaviourTypes (bug 2026-07-02: the auto-connect menu REPLACED the
  spin-direction menu — SmartBlockEntity keys behaviours by type and all plain scroll behaviours share
  `ScrollValueBehaviour.TYPE`; they also share the "ScrollValue" NBT key). Fix: `AutoConnectScrollOptionBehaviour`
  extends ScrollOptionBehaviour with its own `BehaviourType("droneworks_auto_connect")` (getType override) and its
  own NBT key ("AutoConnect", write/read overridden, no super call). Interaction DISCOVERY iterates behaviours +
  hit-tests slots, BUT the server-side edit packet (`ValueSettingsPacket`) routes by `behaviourIndex ==
  behaviour.netId()` and `netId()` DEFAULTS TO 0 FOR EVERYONE — with two menus both at 0, every edit landed on the
  first one (clicking Drone Network changed the spin direction, user-reported). `AutoConnectScrollOptionBehaviour`
  overrides `netId() = 1`. Any future extra menu on the same BE needs its own distinct netId AND BehaviourType AND
  NBT key — all three collide silently.
- VALUE-BOX PLACEMENT (final, 2026-07-02 — after four user tweaks): PROP uses `PropellerOptionSlot` (state-aware
  CenteredSideValueBoxTransform: allowed faces = any axis ≠ FACING axis; `getLocalOffset` override stashes an
  "upright" flag before super calls `getSouthLocation`): facing up/down → horizontal row at the plate (spin x=4/16,
  connect x=12/16, y=3.0/16); facing sideways (wall-mounted) → VERTICAL STACK (spin y=12/16 top, connect y=4/16
  bottom, x=8/16). Bearing: spin x=5/16, connect x=11/16, y=8/16 on horizontal faces. Do NOT put a value box on the propeller's opposite-facing ("bottom") face — it gets OCCLUDED by the
  mounting block and never shows. On the bearing, the PARENT's spin option slot is immovable (fixed at construction)
  and clipped a second box → `addBehaviours` REMOVES the parent's instance from the behaviours list and re-adds our
  own `ScrollOptionBehaviour<ThrustDirection>` with the left slot (same type + "ScrollValue" NBT key → saved values
  carry over; parent's orphaned field is harmless since its only runtime reader, getDirectionIndependentSpeed, is
  overridden; `getSpinSign()` prefers our `spinDirectionOption`).
- BEARING↔CORE LINK: core `applyControls` collects auto-connect bearings and calls `bearing.setCoreControl(corePos,
  throttle)` each tick — throttle is a COLLECTIVE multiplier on the rotor's mechanical thrust (helicopter collective:
  0 = no lift at full shaft speed), implemented by overriding `getScaledThrust()` (Sable default formula INLINED:
  `-getThrust()*getAirflowScaling()*getCurrentAirPressure()` — Java forbids `Interface.super` when the parent already
  implements it) × coreThrottle. Redstone TILT keeps working while linked (manual vectoring). Failsafe: core exists
  but silent >10 ticks → coreThrottle=0; core BE gone or option flipped to IGNORE → full unlink, back to standalone
  (throttle 1.0). Bearings do NOT participate in the pitch/roll differential, yaw effort, altitude hold, or the HUD
  effective-thrust average (v1 = collective only). LinkedCore/CoreThrottle persisted in NBT.
- Linking is automatic by Sable sub-level — there is no `drone_link` item anymore.
  - A Drone Core owns every Drone Propeller on its sub-level and reads the (single) Drone Controls block on the same sub-level.
  - Detection: `SubLevelContainer.getContainer(level)` + `container.inBounds(worldPosition)` gate, then `container.getPlot(new ChunkPos(worldPosition))`, then iterate `plot.getLoadedChunks()` → `holder.getChunk().getBlockEntities()`. One plot == one sub-level.
  - Single owner per sub-level: among all cores found, the lowest packed `BlockPos` controls; other cores idle. Same lowest-pos rule picks the controller if several exist.
  - Off a sub-level (in-bounds check fails) the core does nothing — there is no drone to fly.

## Propeller Behavior (TRANSMISSION MODEL — rewritten 2026-07)
- LORE/DESIGN: each drone propeller contains an internal TRANSMISSION. The blades spin at the core-commanded RPM
  regardless of input shaft speed, but the commanded blade RPM is capped at `MAX_CONTROLLED_RPM = 256` — the same cap as
  a regular andesite propeller's shaft. The drone prop's advantage is TORQUE (acceleration, control authority), NOT top
  speed: `STATIC_THRUST_MULTIPLIER = 3.0` on collective thrust, faded by the prop-wash model so top speed matches base.
- TOP SPEED = SABLE'S NATIVE AIRFLOW SCALING, NOT OURS (finding 2026-07-02, replaces the short-lived custom wash
  model): `getScaledThrust()` (Sable `BlockEntityPropeller`, confirmed from bytecode) = `-getThrust() *
  getAirflowScaling() * airPressure`, where `getAirflowScaling() = clamp((airflow + v·axis)/airflow, 0, 1)` — thrust
  fades LINEARLY to zero once craft speed along the prop axis reaches `getAirflow()`. So axial top speed ∝ reported
  airflow ∝ commanded RPM, and NO thrust multiplier can raise it. Capping blade RPM at 256 halved airflow → the
  observed 90 km/h axial stall (old 512-RPM build ≈ 180). Fix: `AIRFLOW_MULTIPLIER = 2.0` in the `getAirflow()`
  override (transmission lore: higher-pitch blades move air at 2× wash speed for the same RPM) → axial top back to
  ~180-200 km/h. A custom wash model in the physics tick is REDUNDANT — never re-add one on top of getScaledThrust.
  The core's quadratic body drag (`DRAG_COEFFICIENT`) still handles unpowered dives.
- STRESS = CONSTANT POWER for the commanded blade RPM: `calculateStressApplied()` returns
  `SU_PER_BLADE_RPM(8) * coreCommandedRpm * 0.9999 / max(|shaftSpeed|, 1)`, so total network load = `8 * commandedRpm`
  (max `2048 SU`/prop) no matter how slow the shaft — a slow shaft pays a huge per-RPM impact (torque conversion) and a
  weak power source OVERSTRESSES instead of giving free full thrust. Signal 0 or unlinked-idle → 0. Unlinked props keep
  the base constant impact (8). THE 0.9999 MARGIN IS LOAD-BEARING (added 2026-07-02): impact is a float; at shaft
  speeds that don't divide the SU target exactly in binary, `impact*speed` rounded ~0.0001 SU ABOVE target, so an
  engine sized EXACTLY to the props (user: 8192 SU for 4×2048) tripped overstress. Keep any future stress formula
  strictly ≤ its advertised demand.
- POWER GATE: a prop whose shaft isn't spinning or whose network is overstressed produces NOTHING — no thrust, no
  reaction torque, no yaw authority. Overstress is a real stall, not cosmetic.
- REACTION TORQUE (feature + yaw actuator, in prop `sable$physicsTick`): the blades torque the craft about the prop
  axis, opposite blade spin — `reactionRpm = -signum(shaftSpeed) * spinSign * bladeRpm + coreYawEffort *
  YAW_AUTHORITY_RPM(192)`, applied as an ANGULAR-VELOCITY delta (`REACTION_RATE_PER_RPM = 0.005`) because Rapier torque
  impulses are inert against the craft's yaw inertia (measured earlier). `bladeRpm` = commandedRpm (linked) or |shaft|
  (unlinked). An imbalance yaws the craft — intended feature; commanded yaw rides on top as a uniform per-prop change.
- SABLE HANDLE FRAME CONVENTIONS (bug fixed 2026-07-02, cost a flight test): `applyImpulseAtPoint` is PLOT-LOCAL
  (point in block coords, direction = raw facing — leaning translates correctly), but `addLinearAndAngularVelocity` /
  `getLinearVelocity` / `getAngularVelocity` are WORLD-frame. The reaction axis must therefore be
  `logicalPose().transformNormal(facing)` — passing the raw local facing matched upright flight but REVERSED the
  torque's body-frame sign when inverted (180° pitch), turning the yaw damping loop into positive feedback →
  uncontrollable yaw spin (user-reported). Any future velocity-delta actuation must transform its axis to world.
- SPIN DIRECTION MODE (`PropellerMode` SPIN_RIGHT/SPIN_LEFT — CORRECTED twice): the scroll option is the BLADE spin
  direction ONLY, like fitting a CW vs CCW prop. It does NOT touch lift — lift up/down follows the SHAFT rotation
  direction, like the base Aeronautics prop (reverse the shaft below the prop to reverse lift). The mode flips (a) the
  reaction-torque sign and (b) the VISUAL blade rotation (`getSpinSign()` used in
  `DroneworksAndesitePropellerRenderer.getAngle`). So two parallel props on same-direction shafts with opposite modes
  both lift while spinning opposite ways and their torques cancel — the real-quad CW/CCW pair. Lang keys
  `droneworks.propeller.mode.spin_right/spin_left` ("Spin Direction").
  - SIGN CONVENTION (third fix, in-game verified): SPIN_RIGHT = **+1**, SPIN_LEFT = -1 — chosen so the RENDERED blade
    direction matches the label. Deriving the render direction on paper failed twice; trust the in-game check only.
    Icons: SPIN_RIGHT = `I_REFRESH` (drawn clockwise; Create has NO CW-rotate icon), SPIN_LEFT = `I_ROTATE_CCW`.
    Value box: horizontal sides only, y=3.5/16 (prop model is a flat base plate).
  - VISUALS (2026-07-02): (a) blade MODEL flips with the mode — renderer XORs `BasePropellerBlock.REVERSED` with
    `getSpinSign()<0` to pick `ANDESITE_PROPELLER` vs `ANDESITE_PROPELLER_REVERSED` (mirrored blades, like a real
    CW/CCW prop swap); (b) LINKED props' spin SPEED follows THRUST, not shaft speed: client-side `visualBladeAngle`
    advanced in `tick()` at `max(effectivePct*256, 16) RPM` (0.3 deg/tick per RPM; idle floor 16 RPM; frozen when the
    shaft is stopped/stalled), direction = `signum(getSpeed()) * spinSign`; renderer uses `getVisualBladeAngle(pt)`
    for linked props and the old shaft-driven path for unlinked ones.
  - History: v1 wrongly used the mode as a thrust sign flip ("lift on right/left spin") — do not reintroduce.
- FAILSAFE: if the owning core stops refreshing commands for `COMMAND_FAILSAFE_TICKS = 10`, the prop zeroes all core
  commands (signal-loss failsafe; link persists, resumes when the core speaks again). `lastCoreCommandTick` starts at 0,
  NOT Long.MIN_VALUE — `gameTime - MIN_VALUE` overflows negative and never trips (this exact overflow killed the old
  gyroPowered poll).
- Max visual/control tilt is `60` degrees; linked props keep tilt neutral (differential does the leaning); unlinked
  props keep the direct redstone tilt behavior.
- REDSTONE READS EVERYWHERE MUST USE THE DUAL-CONVENTION QUERY (bug fixed 2026-07-02, "directional redstone input
  doesn't work"): vanilla's convention is `getSignal(pos.relative(side), side)`; the prop/bearing readSignal queried
  only `side.getOpposite()`, so directly-adjacent DIRECTIONAL sources (repeater/comparator/dust pointing in) read 0 —
  and `getBestNeighborSignal(adjacentPos)` doesn't cover the block AT the adjacent position, only around it (levers/
  powered blocks worked through it, masking the bug for years). Prop + bearing now use the core's proven read: both
  conventions × (getSignal + getDirectSignal) + the legacy broad fallback.
- Linked props override `getThrust()`/`getAirflow()` from commanded RPM (sign = mechanical shaft spin ONLY; the spin
  mode never touches thrust) and `isActive()` from commanded RPM / control signal so control survives zero throttle
  (airmode).

## Drone Core Control (rewritten 2026-07 — props are the ONLY actuator; the core only measures + computes)
- Core maps top redstone to throttle: `commandedRpm = signal * (MAX_RPM/15)` with `MAX_RPM = 256` (regular andesite
  shaft cap; the drone advantage is torque, see Propeller Behavior). Signal 15 → 256 RPM.
- `DroneCoreBlockEntity implements BlockEntitySubLevelActor`; Sable auto-registers plot BEs that are instanceof it and
  calls `sable$physicsTick(subLevel, handle, dt)` each physics step. The core's physics tick now does ONLY:
  - QUADRATIC BODY DRAG (replaced the hard 200 km/h velocity clamp): `dv = -v*|v|*DRAG_COEFFICIENT(0.003)*dt` →
    free-fall terminal ~58 m/s; powered top speed comes from the prop-wash model.
  - MEASUREMENT for the 20Hz control loops: `bodyPitchRate = -ω·bodyRight`, `bodyRollRate = ω·bodyForward`,
    `bodyYawRate = ω·bodyUp`; attitude angles `bodyPitchAngle = atan2(bodyUp·fwdHoriz, bodyUp.y)` (+ = nose-down) and
    `bodyRollAngle = atan2(bodyUp·rightHoriz, bodyUp.y)` (+ = rolled right) — atan2 (not asin) so an inverted craft
    reads ~180° error and recovers; heading-hold bookkeeping (below). NO control forces are written by the core.
- IMPORTANT (still true): `applyTorqueImpulse`/`applyAngularImpulse` DO NOT WORK for yaw — Rapier routes them through
  inverse inertia and the yaw inertia is huge (torque ~12 → ~0 rotation, measured). Reaction torque is therefore applied
  as angular-velocity deltas in the PROPELLER physics tick.
- YAW = propeller reaction-torque differential (real-quad mechanism). Core rate loop in `applyControls`:
  `desiredYawRate = commanding ? yaw*MAX_YAW_RATE : (headingValid ? clamp(headingError*YAW_HEADING_GAIN, ±MAX_YAW_RATE) : 0)`;
  `yawEffort = clamp((desiredYawRate - bodyYawRate) * YAW_RATE_GAIN, ±1)` → sent to every prop via `setCoreControl`;
  props turn it into reaction torque (`YAW_AUTHORITY_RPM` blade-RPM differential). No prop power → no yaw, automatically.
- YAW AUTHORITY ∝ SPIN BALANCE (added 2026-07-02): `yawEffort *= 2*min(cwCount, ccwCount)/spinningCount` using per-prop
  `getBladeHandedness()` (mode spinSign × shaft direction, 0 when stopped). Commanded yaw torque is a reaction TRADE
  between counter-spinning pairs, so only pairs contribute: an all-same-spin build has ZERO yaw authority — its
  imbalance free-runs and spins the craft (realistic; the user expected and wanted this). Before, the rate loop
  silently cancelled the imbalance with unphysical free counter-torque, which also consumed the whole yaw budget
  ("no spin but also no yaw stabilization" — user-reported). 3CW+1CCW → 50% authority, 2+2 → 100%.
  - Heading hold (in core physics tick): with no yaw input and `bodyUp.y >= YAW_HEADING_HOLD_MIN_UP (0.5)`, capture
    `forwardPerp` (body forward ⊥ bodyUp) as `yawHeadingTarget` when the stick releases;
    `headingError = atan2((forwardPerp × targetPerp)·bodyUp, forwardPerp·targetPerp)` with the stored target
    RE-PROJECTED ⊥ the current bodyUp each tick (degenerate projection → re-capture). ONLY pilot yaw input DROPS the
    lock; a steep attitude (past the 0.5 gate) merely SUSPENDS it — target survives the maneuver and the craft steers
    back to its pre-maneuver heading once near upright (changed 2026-07-02: previously the lock was dropped and
    re-captured the new heading, so aggressive pitch/roll left a permanent yaw offset — user-reported). atan2 is
    wrap-safe (shortest path). Yaw sign confirmed working in game; banked-turn heading change while tilted <60° is
    intentional real physics (bank+pitch = carve), not a bug.
  - Constants: `MAX_YAW_RATE=2.0` rad/s, `YAW_RATE_GAIN=0.8`, `YAW_HEADING_GAIN=1.5`,
    `YAW_HEADING_DEADBAND=1.5°` (retuned 2026-07-02: the original 3.0/0.5 gave closed-loop damping ζ≈0.4 → visible
    left-right yaw hunting in free fall, where nothing else damps yaw; new gains ≈ ζ 0.7 + deadband kills the
    limit cycle around zero — inside the deadband the hold only damps rate, target stays locked. Loop math: with
    4 props the actuator gives A≈3.84 rad/s² per unit effort; ζ = sqrt(A·rateGain)/(2·sqrt(headingGain)) — note A
    scales with PROP COUNT, so many-prop craft are snappier/less damped; retune if a big build hunts again).
- PITCH/ROLL: three control modes in `applyControls` (efforts → per-prop differential by moment arm, as before):
  - DIRECT (right-face redstone 15, flip/acro): raw stick → effort, open loop, fastest flips.
  - ANGLE mode (stabilization ON, bottom face 15) — textbook FC architecture: stick → target tilt angle
    (`MAX_TILT_ANGLE = 30°`), angle error × `ANGLE_GAIN(4.0) × stabilityMultiplier` → desired rate (clamped ±MAX rates)
    → rate loop → prop differential. Centred stick targets level, so SELF-LEVELING happens through the props — the
    non-physical direct angular-velocity leveler (LEVEL_* constants) is REMOVED. Leveling authority is honestly bounded
    by prop thrust; stalled props = no leveling.
  - RATE mode (stab OFF): stick × max rate → rate loop with `PITCH/ROLL_RATE_GAIN (0.3)` while commanding, weak
    `RATE_DAMP_GAIN (0.05)` when centred so rotation coasts.
  - SENSITIVITY SCROLL MENU on the Drone Core (2026-07-02): max pitch/roll rate = `BASE_PITCH/ROLL_RATE (6.0 rad/s) ×
    percent/100`, `between(1,100)`, default `DEFAULT_SENSITIVITY_PERCENT = 50` (= the 3.0 the user liked); 100% = the
    original twitchy tuning. Applies to RATE mode and the ANGLE-mode rate clamp; DIRECT mode stays raw. To host the
    Create menu, `DroneCoreBlockEntity` now extends `SmartBlockEntity` (write/read(clientPacket) replace
    saveAdditional/loadAdditional; `sendData()` replaces sendBlockUpdated; instance `tick()` override runs
    `applyControls` server-side; `DroneCoreBlock.getTicker` returns `SmartBlockEntityTicker` on BOTH sides). Legacy
    cores read behaviour value 0 → getter falls back to 50. Lang key `droneworks.core.sensitivity`.
- The old `gyroPowered` poll is GONE (it also had a Long.MIN_VALUE overflow that kept it permanently false — the reason
  stabilization/rate control silently never engaged). Power gating now lives in the props themselves.
- Only the owner core acts (lowest packed BlockPos on the sub-level). `stabilityMultiplier` from the Drone Controls
  scroll menu = `1.0 + pct/100` (1.0-2.0, widened 2026-07-02 — the old 1.0-1.3 on the angle gain alone was
  imperceptible: the rate clamp bound first). In ANGLE mode it scales the angle gain, the leveling-rate cap
  (`maxRate × stabilityMultiplier`) AND the rate-loop gain, so 100% compounds to a clearly locked-in leveler.
- Config: `DroneworksConfig` dead zones unchanged (rescaled-range dead zone in `DroneControlsBlockEntity.axisInput`).
- Core sends to each linked propeller (via `setCoreControl(corePos, controlSignal, yawEffort, throttle, commandedRpm,
  stabilizationEnabled)`): the signed pitch/roll differential demand, the yaw effort, throttle fraction, commanded RPM,
  and the stabilization flag. Tilt vector and holdPosition plumbing were removed (vestigial).
- Redstone face reads unchanged (strict per-face, both direction conventions, no `getBestNeighborSignal`).
- Config: `DroneworksConfig` (COMMON, registered in `Droneworks` ctor) → `config/droneworks-common.toml`, `[controls]` table with `pitchDeadzone`/`rollDeadzone`/`yawDeadzone` (0-15, default 4). Applied in `DroneControlsBlockEntity.axisInput()`: dead zone is a RESCALED range, not a hard cut — below dz → 0; at dz → smallest step (`1/15`, same lowest angle as redstone-1 with no dz); ramps linearly to full `1.0` at signal 15. So dz is the "new zero" and the top of the range is preserved. (dz<=1 reproduces the original `signal/15`.)
- Core sends to each linked propeller:
  - per-propeller desired horizontal tilt vector based on that propeller's coordinate relative to the core
  - per-propeller throttle mixing
  - throttle fraction
  - commanded RPM
  - hold-position flag when no front/back/side command exists
  - stabilization-enabled flag from bottom redstone
- Redstone face read detail:
  - To read the core top face, code checks `level.getSignal(worldPosition.above(), Direction.DOWN)`.
  - `Direction.DOWN` is from the source block's perspective, meaning signal emitted down into the core's top face.
  - Core also checks `level.getDirectSignal(...)` on the same face for mods that expose direct/strong signal but not weak signal.
  - Core samples both adjacent-source direction conventions (`side` and `side.getOpposite()`) because vanilla helpers and some components disagree on whether the query direction is "toward receiver" or "source output face".
  - Core redstone inputs intentionally do not use `getBestNeighborSignal` fallback, because broad neighbor reads let top throttle bleed into side controls.
- Side control mapping — REAL-DRONE DIFFERENTIAL MIXER (unchanged in the 2026-07 rewrite except where noted):
  - front/back and left/right redstone are read as signed pitch/roll commands; pitch/roll are produced by a THRUST
    DIFFERENTIAL across ALL propellers (never tilt, never one-sided boost). Each prop applies its thrust impulse at its
    own block position (`applyImpulseAtPoint`), so the differential is a torque through the moment arm.
  - ARM ORIGIN = PROPELLER CENTROID (pure couple, core can sit anywhere). FORWARD = THE DRONE CORE'S FACING (mixer axes
    + commander camera); the Drone Controls block supplies magnitudes only, and its pitch/roll are re-projected into the
    core frame when the two blocks face differently.
  - Per-prop distribution: `controlSignal = clamp(-(pitchEffort*(forwardArm/maxFwd) + rollEffort*(rightArm/maxRight)), ±1)`.
    forward>0 = nose-down: front props (forwardArm>0) get NEGATIVE demand, rear POSITIVE.
  - `bodyPitchRate`/`bodyRollRate`/`bodyYawRate` + attitude angles measured in the core `sable$physicsTick`;
    `localForward`/`localRight` published by `applyControls` from the CORE facing. SIGN-SENSITIVE: if an axis feels
    inverted or tumbles instantly (positive feedback), flip that measured rate/angle sign or its gain.
  - AIRMODE + REVERSE (recovery): prop thrust = `collective + control`; `control = getConfigThrust() *
    CONTROL_AUTHORITY_RPM * coreControlSignal`, throttle-independent and SIGNED (a negative demand reverses that prop).
    `CONTROL_AUTHORITY_RPM = 256` now (was 1024 — capped at the blade-RPM max so a prop's differential can't exceed its
    own max thrust). Clamp ceiling reserves headroom for collective×wash + full couple. `isActive()` still returns true
    on `|coreControlSignal|>eps` so control survives zero throttle.
  - KNOWN LIMITATION: the control loops run at the 20Hz core `tick`, not the physics rate. If control feels sluggish or
    buzzes, move effort computation into `sable$physicsTick`.
  - Mode summary: DIRECT (right face 15) = open-loop stick→torque, fast flips; ANGLE (stab on) = stick→tilt angle,
    self-levels through the props; RATE/acro (stab off) = stick→body rate with coast-on-release. All three feed the same
    differential mixer. Needs in-game tuning (ANGLE_GAIN, rate gains, YAW_RATE_GAIN, REACTION_RATE_PER_RPM,
    YAW_AUTHORITY_RPM, STATIC_THRUST_MULTIPLIER, PROP_WASH_SPEED, DRAG_COEFFICIENT).

## Stabilization
- ATTITUDE (pitch/roll/yaw) is handled ENTIRELY by the core's control loops driving the PROPELLERS (differential thrust
  for pitch/roll, reaction-torque differential for yaw). There is NO direct angular-velocity attitude control anymore —
  the old core leveler gyro (LEVEL_* constants) and the old yaw velocity gyro are gone; the core physics tick only
  measures and applies body drag. Do not re-add per-propeller attitude correction OR core velocity-write control.
- The propeller's `updateLinkedStabilizedControl` does only: in stabilization mode, run the throttle PD
  (`updateAltitudeHoldThrottle`). Linked-prop tilt stays neutral (set once in `setCoreControl`).
- Throttle PD (altitude hold) is the ONLY stabilization-mode behavior in the propeller. Stabilization is gated on the
  Drone Core bottom face = redstone `15`; self-leveling in stab mode is the ANGLE-mode loop (see Drone Core Control).
- In stabilization mode, propellers hold the altitude at engage time; `altitudeHoldThrottle` seeds from the pilot's
  top-throttle at engage, then PD-trims. Disabling stabilization returns to the top-face throttle.
- Removed plumbing (2026-07): `coreHoldPosition`, `coreDesiredHorizontalTilt`, `coreThrottleScale` (and their NBT keys
  CoreHoldPosition/CoreThrottleScale); `isSpinning()`; the gyroPowered poll.

## Planned Control Architecture
- DONE: the split below is implemented. Core = top throttle + bottom stabilize (+ right-face acro toggle); `drone_controls` provides pitch/roll/yaw; auto-detection by sub-level replaced `drone_link`; yaw is the propeller reaction-torque differential with an ALWAYS-ON heading-hold (not gated by the stabilization toggle). Even the "later" idea at the end of this section (differential prop torque for realistic yaw) is now the implemented mechanism. The remaining unimplemented item is the generalized force/torque target mixer at the end of this section.
- Original notes (kept for the unimplemented mixer goal):
- Proposed responsibilities:
  - `drone_core`
    - Owns linked propellers.
    - Runs the mixer/stabilizer.
    - Drone origin for the mixer is the PROPELLER CENTROID, not the core's own position (core can be placed anywhere).
    - Reads top throttle and bottom stabilization toggle.
  - `drone_controls`
    - Links to a Drone Core, similar to Drone Link workflow.
    - Reads pilot redstone commands:
      - front/back: pitch command
      - left/right: roll command
      - top/bottom: yaw command
    - Sends those commands to the linked core.
- Yaw control should be explicit, not implicit from roll:
  - Real FPV drones roll without automatically yawing.
  - Yaw input should command yaw rate or yaw angle.
  - With no yaw input and stabilization enabled, the drone should hold the same yaw/heading.
  - When yaw input is active, yaw target should update; when input returns to zero, hold the new heading.
- First yaw actuation implementation should probably use tangential propeller tilt:
  - Compute each propeller radial vector from core to propeller.
  - Tangential vector is perpendicular to that radial vector.
  - Positive yaw tilts propellers tangentially one way; negative yaw tilts them the other way.
  - Later, if propeller reaction torque is modeled, differential clockwise/counterclockwise prop torque can be added for more realistic yaw.
- Longer-term mixer should target desired force and torque, not direct per-propeller guesses:
  - desired collective lift
  - desired roll torque
  - desired pitch torque
  - desired yaw torque
  - distribute across linked propellers by position, facing, rotation direction, available thrust, and tilt limits.

## Drone Remote Control (added 2026-07-03)
- `droneworks:drone_remote_control` item (`DroneRemoteControlItem`, placeholder texture = create's linked controller).
  Right-click a Commander Seat → link (seat PLOT pos + dimension stored in CUSTOM_DATA: DroneworksSeat/DroneworksSeatDim).
  Right-click air/ground → TOGGLE remote view. The operator's BODY STAYS PUT with full hotbar/item control (piloting is
  done with a Create Linked Controller in hand → wireless redstone → Drone Controls; per user design). Exit = right-
  click again, or auto (range breach / seat gone / craft disassembled / death / dimension change / logout).
- SERVER (`remote/DroneRemoteSessions`, GAME bus): session map UUID→{dim, seatPos}. Each tick validates; every 20
  ticks arms timeout chunk tickets (TicketType "droneworks_remote_view", 60-tick expiry, radius 2) around BOTH the
  craft's world chunk AND its plot chunk (craft blocks keep ticking → physics keeps flying beyond any player);
  every 10 ticks sends `RemoteViewStatusPayload` {active, seatPos, craft world center}. Seat world pos via
  `Sable.HELPER.projectOutOfSubLevel(level, Vec3.atCenterOf(seatPlotPos))`. Sub-level from seat: container.getPlot +
  match `sub.getPlot()==plot` over `getAllSubLevels()`.
- REMOTE VIEW FORCES NOTHING (final, 2026-07-03 — after THREE forcing mechanisms each broke it differently). The
  remote view ONLY relocates the client camera to a drone Sable is ALREADY syncing under its normal
  `sub_level_tracking_range` (Sable config, default 320 blocks from the operator's STANDING position). Effective
  remote range ≈ 320 blocks; further needs a dedicated sub-level chunk-loading mod. THREE THINGS THAT MUST NOT BE
  REINTRODUCED (each caused a distinct bug, all diagnosed from bytecode/logs):
  1. `SubLevelTrackingPlugin.neededPlayers()` — only forces MOVEMENT updates, NOT `getTrackingPlayers()` membership;
     made a far client RENDER a craft the server didn't authorize → server reverted block edits (ghost) + dead
     controller.
  2. Forcing `SubLevelTrackingSystem.shouldLoad`=true via mixin — made the operator a full tracker, BUT when the
     drone flew beyond the CLIENT's render distance the client dropped the plot chunk while the server kept
     force-syncing → "Received a sub-level movement packet for a non-existent sub-level" flood on the render thread +
     a multi-second FREEZE (seen in logs at collision-with-tree). Removed.
  3. Vanilla `addRegionTicket` on the drone's Sable-managed PLOT chunk — creates a SHADOW normal LevelChunk over
     Sable's sub-level chunk; block edits hit the wrong copy, Sable syncs its copy back (blocks "return to place",
     unbreakable), redstone receivers desync (controller dead). Persisted via chunk cache. Removed.
  KEY SABLE FACT: `getTrackingPlayers()` (authorizes block sync AND interaction) is DISTANCE-ONLY via `shouldLoad`;
  there is no clean public way to extend it without the render-distance desync above. So: don't. Rely on 320 blocks.
- NETWORKING (first in the mod): `remote/DroneworksNetwork` (MOD bus, RegisterPayloadHandlersEvent, registrar "1"),
  payload `RemoteViewStatusPayload` (StreamCodec.composite). Client handler guarded behind
  `FMLEnvironment.dist == CLIENT` so the client class never loads on a dedicated server.
- CLIENT (v3 — TWO failed approaches first, learn from them):
  (v1) custom chase-cam resolving the sub-level by WORLD POSITION → lookups failed/lagged on the 0.5s payload → no
  HUD + camera snapping to server pings.
  (v2) invisible camera-anchor entity + `Minecraft.setCameraEntity(anchor)` → vanilla HIDES THE HOTBAR and the whole
  survival GUI whenever the camera entity is not a Player (Gui.getCameraPlayer() null) → user couldn't use the
  wireless controller; anchor also sat inside hull collision → third-person zoom collapsed to clipping first-person +
  flicker. NEVER swap the camera entity for this feature.
  (v3/v4) `CameraMixin` on `Camera.setup` TAIL overriding position/rotation (player stays camera entity — hotbar
  intact): STILL read as "first person, can't adjust the camera" — the PACK'S ADJUSTABLE CAMERA MOD shapes the real
  seated third-person view and it orbits the CAMERA ENTITY, so no position override can reproduce it. Lesson: to
  "trigger the same mechanism as sitting" (user's words, correct), the camera ENTITY must actually be at the seat.
  (v7, CURRENT — OWN CAMERA, copy of Sable's mechanism; fake pilot/mount/camera-types ABANDONED): Sable's camera
  types are FORCE-VALIDATED against `getVehicleSubLevel(cameraEntity)` — Sable's own entity-on-sub-level tracking,
  which NOTHING client-side can fake (their MinecraftMixin resets the type; hand rendered + scroll uncaptured = the
  telltale that the type never stuck). v7: `CameraMixin` (Camera.setup TAIL) applies
  `DroneworksRemoteView.computeCameraPose(pt)`: base = observed sub-level's `renderPose(pt).position()` (THE base
  Sable's seated camera uses — its pose origin, verified in bytecode), yaw = eased craft heading (180°/s continuous),
  pitch = operator mouse; camPos = base − look × zoomDistance. OWN SCROLL-ZOOM: `InputEvent.MouseScrollingEvent`
  canceled while active, wheel adjusts zoomDistance (default 8, 2–48, step 2 — hotbar stays on number keys, same UX
  as the real seat); `RenderHandEvent` canceled while active (no first-person hand). Player entity/camera
  entity/camera type ALL untouched → nothing for Sable or other mods to fight; commander camera fully reverted to
  seated-only. Multiplayer-clean: view is 100% client-side. CONFIRMED WORKING IN FLIGHT 2026-07-03.
- v7 POLISH (same day): `Camera.isDetached` injected to return TRUE while remote is on — that's the flag the level
  renderer uses to draw the LOCAL player's own body (without it the operator was invisible at the activation spot);
  also suppresses view bobbing consistently. Propeller SOUND generalized: `PropellerSoundInstance.tick` +
  `DroneworksPropellerSound` resolve the observed craft via riding OR `DroneworksRemoteView.getObservedSubLevel()`,
  so the thrust-scaled loop plays during remote sessions too.
  (v6 — historical, kept for the bytecode findings): the commander seat's third person + scroll zoom is SABLE'S
  OWN camera (`mixin/camera/camera_zoom/CameraMixin.sable$setup`), and its gate (read from bytecode) is: camera type
  ∈ {SUB_LEVEL_VIEW, SUB_LEVEL_VIEW_UNLOCKED} AND `Minecraft.cameraEntity.getVehicle() != null` AND
  getContaining(position) is a sub-level. NO VEHICLE → vanilla first-person fallback — the single root cause of every
  "still first person" failure. Fix: the fake pilot `startRiding(mount, true)` a client-only ITEM_DISPLAY dummy,
  both placed at the seat every tick/frame — Sable's real seated camera then engages, scroll zoom included. There is
  NO third-person-distance mod in the pack (only CameraOverhaul + OkZoomer); it was Sable all along.
  (v5 — fake pilot): `DroneworksRemoteView` creates a client-only `RemotePlayer` with the operator's
  GameProfile (never added to the level → no body/collision/server presence), positions it every tick+frame at the
  seat (`renderPose(pt).transformPosition(seat + 0.5/-0.4/0.5)`, feet offset so the eye matches a seated player's)
  and makes it the camera entity via `Minecraft.setCameraEntity`. Because the camera entity IS a Player, the survival
  GUI renders — the pilot MIRRORS the operator every tick (`Inventory.replaceWith` + selected, health, food level,
  XP), so the visible hotbar is the real one and item use still runs on the real LocalPlayer. Mouse pitch is copied
  to the pilot (vertical look free); `DroneworksCommanderCamera` pins the pilot's yaw (remote branch:
  `updateCameraAnchor(pt)` every frame, even during free-look). NO Camera mixin — vanilla/Sable/pack camera mods all
  operate naturally on the pilot, exactly like sitting. Riding something real releases the pilot (real view wins).
  Historical detail of v3/v4 below kept for reference:
  v3/v4 detail: eye = seat plot pos through renderPose; yaw eased 180°/s; pitch = mouse; `DroneworksRemoteView.computeCameraPose(pt)`: eye = seat plot pos
  (+0.5/+0.85/+0.5) through `renderPose(pt).transformPosition` (smooth); yaw = craft heading with the continuous +
  180°/s ease (own copy, System.nanoTime delta); PITCH = the player's mouse xRot (vertical look stays free); camera
  camera = VANILLA'S OWN THIRD-PERSON SEQUENCE via the mixin: setRotation, setPosition(seat eye), then
  `move(-getMaxZoom(4), 0, 0)` (@Shadow of the PRIVATE getMaxZoom with a dummy body) — the exact back-off + craft-
  aware clip clamp the seated view runs, giving the identical over-the-shoulder distance. (Earlier attempts: a manual
  clip ray clamped to the eye — Sable's `clip_overwrite/BlockGetterMixin` makes clip hit the craft's own hull from
  inside the cockpit; a fixed no-clip offset buried the camera in the hull behind the seat. Use vanilla's zoom.)
  Returns null (no override) when inactive or when the player is physically riding something.
- REDSTONE-LINK FACT (for ground piloting): Sable's `compatibility/create/redstone_links/
  RedstoneLinkNetworkHandlerMixin` projects BOTH link endpoints out of sub-levels before Create's range check
  (instance linkRange = 2000), so a handheld Linked Controller reaches craft receivers from the ground. If "the
  controller only works in remote": likely the CLICK was consumed by the craft (crosshair on a block → useOn eats it
  and the controller never toggles); aim at the sky to activate. `DroneworksCommanderCamera`: camera-TYPE management
  covers seat OR remote (SUB_LEVEL_VIEW_UNLOCKED also hides the first-person hand over the remote feed), but the yaw
  PINNING is seated-only — the remote must never touch the player's rotation (it's the operator's real body).
- SUB-LEVEL RESOLUTION MUST BE PLOT-BASED, NOT POSITION-BASED (the first version's bug): client + server both resolve
  via `container.getPlot(new ChunkPos(seatPos)).getSubLevel()` — `Sable.HELPER.getContaining(worldPoint)` with the
  0.5s-stale payload centre failed/lagged, which killed the HUD and anchored the camera to 10-tick server pings (the
  "teleport every second"). Server craft centre now = `subLevel.boundingBox().center()` (not projectOutOfSubLevel).
- HUD: seated branch first (commander camera is active during remote too — check the actual vehicle ride first),
  else remote's observed sub-level. AGL raycast may read "--" when far terrain isn't client-loaded — graceful.
- CONFIG: `[remote] range` double, DEFAULT 0 = unlimited; >0 = max operator↔drone distance, breach ends the session.

## Commander Seat / Camera
- Goal: a pilot "Commander Seat"; while seated, a third-person camera follows the contraption (yaw+roll+pitch), centered, a bit further back and above, framing the whole craft; holding a key (default C) gives free-look; auto-engages on sitting.
- KEY FINDING: the "contraption camera" is SABLE's, not Aeronautics' (Aeronautics has no camera/seat code). Sable provides:
  - Two extra `CameraType`s: `SableCameraTypes.SUB_LEVEL_VIEW` (locked) and `SUB_LEVEL_VIEW_UNLOCKED` (free-look), added to the F5 cycle.
  - `EntitySubLevelRotationHelper.shouldCameraRotate()` = true for EVERY camera type except `SUB_LEVEL_VIEW_UNLOCKED`; so plain THIRD_PERSON already rotates with the contraption, and UNLOCKED is the one "free-look" type.
  - `EntitySubLevelUtil.getCustomEntityOrientation(entity, partialTick)` → `Quaterniondc` = the rider's full orientation incl. sub-level (public API, use this for a custom camera).
  - `ClientSubLevel.renderPose(partialTick)` → interpolated client pose.
- Reference (CONFIRMED from bytecode of `neoforge/mixin/camera_rotation/CameraMixin`, injects into `net.minecraft.client.Camera`): for every camera type except `SUB_LEVEL_VIEW_UNLOCKED`, Sable (a) `sable$rotateView` premultiplies the camera basis by `ClientSubLevel.renderPose()` orientation and recomputes yRot/xRot, and (b) `sable$setPosition` transforms the camera position by `renderPose().transformPosition(pos)`. The LOCKED types are NOT usable for our follow cam: even pinning the rider's local look, the yaw still slides (tested in-game — "yaw slides away and not locks"). So we stay on `SUB_LEVEL_VIEW_UNLOCKED` (the one type Sable does NOT transform) and pin the camera ourselves.
- Chosen approach (DONE — PLAYER-YAW-PIN, no mixin): the Camera mixin was REVERTED. The user preferred this simpler approach because vanilla/Sable third-person stays intact, so scroll-to-zoom still works (the mixin hard-coded the distance and killed zoom), and it didn't teleport at 180°. Select `SUB_LEVEL_VIEW_UNLOCKED` while seated (the one type Sable does NOT view-transform) and pin the player's yaw to the craft heading each frame; Sable/vanilla then place the third-person camera behind the pinned look.
  - WHY the mixin was dropped: it owned position+rotation (lag-free in theory) but hard-coded distance (no zoom), and its hard uprightness gate caused a 180° camera teleport. The pin approach keeps zoom; combined with the rate-limited ease (below) it tracks tightly in normal flight and slides smoothly (no teleport) through maneuvers.
  - `commander_seat` block extends Create `SeatBlock` (subclass only, so the client can detect it). Keybind `DroneworksKeyMappings.COMMANDER_FREELOOK` (C, IN_GAME) releases the pin → free look.
  - `DroneworksCommanderCamera` (GAME bus, client): `ClientTickEvent.Post` sets/clears `SUB_LEVEL_VIEW_UNLOCKED` based on riding a `CommanderSeatBlock` seat. `RenderFrameEvent.Pre` advances the heading + eased camera yaw and pins all six yaw fields (`setYRot/yRotO`, `setYBodyRot/yBodyRotO`, `setYHeadRot/yHeadRotO`) to `cameraHeading` (positions the third-person camera); `ComputeCameraAngles` sets the look yaw to `cameraHeading` + roll 0.
  - FOLLOW = RATE-LIMITED EASE (replaced the hard per-frame lock + spike guard, which teleported on resume): keep a continuous TARGET heading and move `cameraHeading` toward it by at most `MAX_CATCHUP_DEG_PER_SEC` (180°/s) per second (`maxStep = 180 * 0.05 * realtimeDeltaTicks`, framerate-independent via `DeltaTracker.getRealtimeDeltaTicks()`). Normal flight: per-frame target change < cap → camera == target EXACTLY (no lag). Maneuver/flip/inversion-resume: big jump → camera EASES over a fraction of a second (the user's "unlock during maneuvers, then slide back to heading"). This also removes the need for a spike guard (a glitch frame is just eased away). `MAX_CATCHUP_DEG_PER_SEC` is the main feel knob.
  - HEADING = SWING-TWIST about world-up (`computeRawHeading`): take the render-pose orientation `q`, extract the pure rotation about Y as `normalize(0, q.y, 0, q.w)`, apply it to the Drone Core's `FACING` (local), `heading = atan2(-x, z)`. This is STABLE through steep pitch/roll. CORRECTION of an earlier note: we previously switched to "project the FULL-orientation nose onto horizontal" believing the yaw-only/swing-twist quaternion "drifts when tilted" — that was a misattribution (the real "yaw slides" complaint was the LOCKED Sable camera, a different thing). The nose-projection is the one that fails: near 90° pitch the nose points ~vertical, its horizontal projection collapses, and the heading drifts sideways then snaps (the reported "camera goes left / falls out of focus / snaps back at 90° pitch"). Swing-twist (verified by hand incl. combined yaw+90° pitch) returns the true heading and only goes ill-conditioned/undefined near FULL inversion.
  - INVERSION HOLD (`INVERSION_HOLD_SQR = 0.03`): hold the last heading when `twistLengthSqr = q.y²+q.w² < 0.03` — i.e. within ~20° of full inversion, where yaw-about-vertical is undefined. `twistLengthSqr` is 1 upright / for any pure yaw, ~0.5 at 90° pitch (so 90° pitch TRACKS, not held), → 0 at 180°.
  - SPIKE GUARD: REMOVED. It was a hard per-frame "hold if heading jumps > N°" check; even relaxed (12°→90°) it conflicted with the goal and the rate-limited ease makes it redundant (any jump, glitch or real, is just eased). History: 12° held for multiple frames in the near-inversion band during fast flips → "falls out of lock"; raising it then teleported on the inversion-resume jump → replaced wholesale by the ease.
  - "NORTH TELEPORT" (one-frame camera whip at exactly heading == ±180 / north, from either side) = a ±180 WRAP straddling a LINEAR yaw lerp downstream. `getViewYRot` is `Mth.lerp(partialTick, yHeadRotO, yHeadRot)`; pinning the `*O` yaws (`yRotO/yBodyRotO/yHeadRotO`) did NOT fix it (tested) → the straddling lerp is elsewhere too (likely Sable's camera path), not just `getViewYRot`.
  - FIX (works regardless of WHERE the lerp is): make the heading value itself CONTINUOUS / never-wrapping. `continuousHeading()` accumulates the wrap-safe delta (`Mth.degreesDifference(lastHeading, raw)`) onto a running `lastHeading`, so it passes through north as ...179,180,181... instead of +180→−180. A continuous value has no wrap for ANY lerp to straddle. `lastHeading` is then unbounded (fine: sin/cos handle it; the seated player's networked yaw is wrapped server-side and we re-pin every frame anyway). We still pin all six yaw fields to this continuous value. Spike guard (>12°/frame delta → hold) still rejects the 180°-pitch nose-projection reversal. NOTE: pinning the `*O` yaws is still done and is harmless/belt-and-suspenders, but the continuity is what actually fixes the teleport.
  - Aim is also set in `ViewportEvent.ComputeCameraAngles` (`event.setYaw(heading)`+`setRoll(0)`) recomputed at the camera's own `getPartialTick()` (the "best" version had this; rewrites had dropped it). Heading math is `computeRawHeading(player, vehicle, partialTick)`, shared. Sable does NOT mangle `setYaw` in `SUB_LEVEL_VIEW_UNLOCKED`. A `[Droneworks cam]` prePT/camPT diagnostic remains for confirming any residual partial-tick gap.
- Build/deploy: `./gradlew build` then copy `build/libs/droneworks-0.1.0.jar` to `<instance>/minecraft/mods/droneworks-0.1.0.jar`; game must be restarted to load it (the running instance does not hot-reload).
- MIXIN INFRA: RE-ADDED 2026-07-02 for the tilting-bearing contraption tilt (`ControlledContraptionEntityMixin`, see
  the tilting_propeller_bearing section). Setup: `droneworks.mixins.json` (package `com.lowtierchud.droneworks.mixin`,
  `compatibilityLevel JAVA_21`, `client` list) registered via `[[mixins]] config="..."` in
  `src/main/templates/META-INF/neoforge.mods.toml`; NO refmap key (Mojmaps match at runtime); mixin annotations
  resolve from NeoForge with no extra gradle dep. (The earlier `CommanderCameraMixin` was added then reverted — the
  camera uses the pin approach instead.)
- Stage 3 (TODO, would need owning the camera again): frame the WHOLE contraption by its sub-level bounds; the pin approach can't set distance (Sable/vanilla owns position).
- Create/Sable are on the compile classpath transitively (propeller extends Aeronautics→Create KineticBlockEntity), so importing `com.simibubi.create...SeatBlock`/`SeatEntity` and `dev.ryanhcode.sable...SableCameraTypes` compiles.

## Flight HUD (War-Thunder-style, `DroneworksFlightHud`, client GAME bus)
- Shows only while seated in the Commander Seat (gated on `DroneworksCommanderCamera.isActive()`). Telemetry gathered once per `ClientTickEvent.Post`; drawn each frame on `RenderGuiEvent.Post`.
- DATA SOURCES (all client-side from the rider's `ClientSubLevel = Sable.HELPER.getContaining(level, vehicle.position())`):
  - Bounds: `clientSubLevel.boundingBox()` → `BoundingBox3dc` (world AABB). `center()` and `minY()`.
  - VELOCITY is NOT exposed client-side (`latestNetworkedVelocity` is private) → DERIVED from the bounds-`center()` delta per tick (`*20` → m/s), low-pass smoothed (`VELOCITY_SMOOTHING=0.25`). Vertical speed = velocity.y; ground speed = horizontal magnitude ×3.6 km/h.
  - ALTITUDE AGL: `level.clip(ClipContext COLLIDER/NONE)` straight DOWN from `(center.x, minY, center.z)`; AGL = `minY − hit.y`. Works because sub-level blocks live in a separate plot region, so the downward ray hits world terrain, not the craft.
  - THRUST (final form 2026-07-02): HUD "THR n%" and the propeller sound use `core.getEffectiveThrustSignal()` —
    average per-prop `getAppliedThrustFraction()` = the throttle IN EFFECT (pilot stick, or altitude-hold trim in stab
    mode), 0 when stalled/overstressed. Deliberately normalised to CURRENT conditions, NOT absolute static max: an
    absolute normalisation let Sable's airflow/pressure scaling drag a full-stick reading to ~25% ("very unintuitive",
    user). Full stick = 100% at any speed; stab hover shows the real trim (~25-35% — realistic, torque-rich props);
    dead drone = 0% + silent. Aggregated in `applyControls`, whole percent, synced on change ("EffectiveThrust" tag;
    "TopRedstone" still carries the raw commanded top-face signal). The client visual blade spin uses the same
    percent.
  - Craft forward/right (for splitting velocity into lateral drift vs forward) from the core facing transformed by `renderPose().orientation()`, horizontal-projected.
- RENDERING: centre is a STATIONARY reticle (gapped cross) with an ARROW (line + `^` arrowhead, `drawArrowhead`) pointing FROM centre OUT to the velocity point (offset by lateral drift x / climb-dive y, `VELOCITY_PIXELS_PER_MPS=5`, clamped `±VELOCITY_MAX_OFFSET=70`) — the user wanted a connected arrow, not a free-floating marker. LEFT text block THR (raw 0-15) + SPD; RIGHT altitude ladder + pointer + `±m/s` vertical speed. Colors `HUD_COLOR=0xFF34FF34` / `HUD_DIM`.
- `drawLine(g,x1,y1,x2,y2,color)` helper draws any-angle 1px lines by rotating an axis-aligned `GuiGraphics.fill` via the gui `PoseStack` (`Axis.ZP.rotation(atan2(dy,dx))`) — GuiGraphics has no diagonal-line primitive.
- TODO/polish ideas: scrolling altitude ladder; pitch ladder/horizon line; proper flight-path-angle (atan of components vs forward speed) instead of raw component offset; tune positions/scales.

## Textures / Models
- Custom textures since 2026-07-02 (user-drawn atlases): `textures/block/drone_core.png` and `drone_controls.png` are
  64×64 six-face atlases wired via `template_atlas_cube`. `commander_seat.json` parents CREATE's `create:block/seat`
  (half-slab + item display transforms) with textures overridden to local copies of Create's black seat:
  `commander_seat_top/side/bottom.png` — edit those to reskin the seat. Cross-mod model parents resolve at runtime
  (Create is a required dep).
- PROPELLER MODELS ARE NOW OURS (2026-07-02): `models/block/drone_propeller/{block,item,propeller,propeller_reversed}.json`
  are clones of Aeronautics' andesite propeller models with the blade texture re-pointed to
  `droneworks:block/propeller` (`textures/block/propeller.png`, 32×32, copied from the Aeronautics jar — EDIT THIS to
  reskin the drone prop without touching regular Aeronautics props). Blockstate + item model retargeted. The spinning
  blades use `DroneworksPartialModels.PROPELLER/PROPELLER_REVERSED` (Flywheel `PartialModel.of`), initialized from the
  `Droneworks` constructor behind an `FMLEnvironment.dist == CLIENT` guard (must run before model baking; mirrors
  `AeroPartialModels.init()`). Break-particle textures still reference aeronautics/create (cosmetic).
- `textures/block/andesite_casing.png` — copied from the Create 6.0.10 jar as a base/placeholder tile.
- `textures/block/cube_atlas.png` — 64×64 SIX-FACES-IN-ONE-PNG atlas (16px cells, generated by tiling the andesite
  casing; scratchpad script `make_atlas.py` decodes/encodes PNG with pure stdlib since no PIL/ImageMagick on system).
  Cell layout: row 0 = North(0,0) South(16,0) East(32,0) West(48,0); row 1 = Up(0,16) Down(16,16); rest transparent.
- `models/block/template_atlas_cube.json` — full-cube model with per-face UVs into the atlas (UV cell = 4 units since
  UV space is 0-16 across the whole 64px texture). Child models set `"parent": "droneworks:block/template_atlas_cube"`
  and override the `atlas` texture key with their own 64×64 atlas. Face names are MODEL-space; the blockstate's per
  `facing` y-rotations (already present for core/controls) orient them in world.

## Important Files
- `src/main/java/com/lowtierchud/droneworks/content/DroneCoreBlockEntity.java`
- `src/main/java/com/lowtierchud/droneworks/content/DroneCoreBlock.java`
- `src/main/java/com/lowtierchud/droneworks/content/DroneControlsBlockEntity.java`
- `src/main/java/com/lowtierchud/droneworks/content/DroneControlsBlock.java`
- `src/main/java/com/lowtierchud/droneworks/content/DroneworksAndesitePropellerBlockEntity.java`
- `src/main/java/com/lowtierchud/droneworks/content/CommanderSeatBlock.java`
- `src/main/java/com/lowtierchud/droneworks/client/DroneworksCommanderCamera.java`
- `src/main/java/com/lowtierchud/droneworks/client/DroneworksFlightHud.java`
- `src/main/java/com/lowtierchud/droneworks/client/DroneworksClientCores.java` (owner-core lookup shared by camera/HUD/sound — same lowest-pos rule as the mixer)
- `src/main/java/com/lowtierchud/droneworks/content/DroneRemoteControlItem.java`
- `src/main/java/com/lowtierchud/droneworks/remote/DroneRemoteSessions.java` (server sessions, tickets, Sable tracking plugin)
- `src/main/java/com/lowtierchud/droneworks/remote/DroneworksNetwork.java` + `RemoteViewStatusPayload.java`
- `src/main/java/com/lowtierchud/droneworks/client/DroneworksRemoteView.java` + `mixin/CameraMixin.java`
- `src/main/java/com/lowtierchud/droneworks/content/TiltingPropellerBearingBlockEntity.java` + `TiltingPropellerBearingBlock.java`
- `src/main/java/com/lowtierchud/droneworks/mixin/PropellerBearingContraptionEntityMixin.java`
- `src/main/java/com/lowtierchud/droneworks/client/DroneworksKeyMappings.java`
- `src/main/java/com/lowtierchud/droneworks/DroneworksConfig.java`
- `src/main/java/com/lowtierchud/droneworks/content/DroneworksAndesitePropellerBlock.java`
- `src/main/java/com/lowtierchud/droneworks/registry/DroneworksBlocks.java`
- `src/main/java/com/lowtierchud/droneworks/registry/DroneworksBlockEntities.java`
- `src/main/java/com/lowtierchud/droneworks/registry/DroneworksCreativeTabs.java`

## Recent Known Issue Context
- User reported top input on Drone Core did not affect linked propeller throttle.
- Fix applied: core redstone reads now use only the neighbor face opposite the core side.
- Do not re-add broad `getBestNeighborSignal` fallback on the core; it can make top throttle bleed into side pitch/strafe inputs.
- If throttle still appears not to work in-game, next debug step should add temporary visible/status output or logging of `throttleSignal`, `coreThrottle`, and `coreCommandedRpm` when a linked propeller receives `setCoreControl`.
