package dev.pixelfire.movable.craft;

import dev.pixelfire.movable.config.CraftType;
import dev.pixelfire.movable.core.detect.Detector;
import dev.pixelfire.movable.core.geom.Cells;
import dev.pixelfire.movable.core.geom.Heading;
import dev.pixelfire.movable.core.geom.Hull;
import dev.pixelfire.movable.core.motion.Body;
import dev.pixelfire.movable.core.motion.Drive;
import dev.pixelfire.movable.core.motion.Driver;
import dev.pixelfire.movable.core.motion.Motion;
import dev.pixelfire.movable.core.motion.RailTrack;
import dev.pixelfire.movable.core.motion.Terrain.Kind;
import dev.pixelfire.movable.core.store.CraftRecord;
import dev.pixelfire.movable.core.store.CraftRecord.Payload;
import dev.pixelfire.movable.core.store.CraftRecord.Site;
import dev.pixelfire.movable.core.store.CraftRecord.State;
import dev.pixelfire.movable.event.CraftLaunchEvent;
import dev.pixelfire.movable.storage.BlockEntities;
import dev.pixelfire.movable.world.WorldTerrain;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Directional;
import org.bukkit.block.data.Rotatable;
import org.bukkit.entity.Hanging;
import org.bukkit.entity.Player;
import org.bukkit.util.BoundingBox;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * Turns blocks in the world into an active craft: find them, check them, draw them, then lift them.
 *
 * <p>The drawing appears before the blocks go, so nothing blinks. Until the first block is lifted the whole
 * thing can be dropped without a trace.
 */
final class Launch implements Job, Detector.Source {
    private enum Step { FIND, READ, PROTECTION, MEASURE, PREPARE, DRAW, LIFT, FINISHED }

    /** Thrown to stop a launch that has not changed the world yet. */
    private static final class Refused extends RuntimeException {
        final transient Refusal refusal;

        Refused(String key, Object... values) {
            super(key, null, false, false);
            this.refusal = new Refusal(key, values);
        }
    }

    private static final double SURFACE = 8.0 / 9.0;

    private final CraftManager manager;
    private final Block helm;
    private final CraftType type;
    private final Player player;
    private final UUID owner;
    private final String ownerName;
    private final String name;
    private final boolean inspectOnly;
    private final Consumer<Object> done;
    private final World world;
    private final CraftRecord known;
    private final WorldTerrain terrain;
    private final float forward;

    private Step step;
    private Detector detector;
    private long[] cells;
    private BlockData[] data;
    private int next;
    private Protection protection;
    private Hull hull;
    private int[] visible;
    private Craft craft;
    private Site origin;

    /**
     * @param player who asked, or null to skip everything that needs a player
     * @param known the craft already registered at this helm, or null
     * @param rescan look for blocks again even if the craft is known
     * @param done receives the {@link Craft}, a {@code long[]} of cells when only inspecting, or a {@link Refusal}
     */
    Launch(CraftManager manager, Block helm, CraftType type, String name, Player player, UUID owner,
           String ownerName, CraftRecord known, boolean rescan, boolean inspectOnly, Consumer<Object> done) {
        this.manager = manager;
        this.helm = helm;
        this.type = type;
        this.name = name;
        this.player = player;
        this.owner = owner;
        this.ownerName = ownerName;
        this.known = known;
        this.inspectOnly = inspectOnly;
        this.done = done;
        this.world = helm.getWorld();
        this.terrain = manager.terrain(world);
        BlockFace front = front(helm.getBlockData());
        this.forward = Heading.of(-front.getModX(), -front.getModZ());
        if (known != null && !rescan) {
            recall();
            this.step = Step.READ;
        } else {
            boolean guard = !type.drive().floats();
            this.detector = new Detector(this, 0, 0, 0, type.maxBlocks(), guard);
            this.step = Step.FIND;
        }
    }

    /** The side of a sign that is read from, to the nearest quarter turn. */
    static BlockFace front(BlockData sign) {
        if (sign instanceof Directional directional) {
            return directional.getFacing();
        }
        if (sign instanceof Rotatable rotatable) {
            BlockFace face = rotatable.getRotation();
            return switch (Heading.quarters(Heading.of(face.getModX(), face.getModZ()))) {
                case 1 -> BlockFace.WEST;
                case 2 -> BlockFace.NORTH;
                case 3 -> BlockFace.EAST;
                default -> BlockFace.SOUTH;
            };
        }
        return BlockFace.SOUTH;
    }

    @Override
    public boolean isSolid(int x, int y, int z) {
        return terrain.kind(helm.getX() + x, helm.getY() + y, helm.getZ() + z) == Kind.SOLID;
    }

    @Override
    public boolean isCraft(int x, int y, int z) {
        int wx = helm.getX() + x;
        int wy = helm.getY() + y;
        int wz = helm.getZ() + z;
        if (wy < world.getMinHeight() || wy >= world.getMaxHeight() || !world.isChunkLoaded(wx >> 4, wz >> 4)) {
            return false;
        }
        if (!manager.table().isCraft(world.getType(wx, wy, wz))) {
            return false;
        }
        CraftRecord other = manager.store().covering(world.getUID(), wx, wy, wz);
        return other == null || other == known;
    }

    /** Takes the remembered blocks that are still there. */
    private void recall() {
        Site site = known.site();
        LongArrayList still = new LongArrayList(known.cells.length);
        for (long cell : known.cells) {
            long turned = Cells.turn(cell, site.quarters());
            int x = helm.getX() + Cells.x(turned);
            int z = helm.getZ() + Cells.z(turned);
            if (world.isChunkLoaded(x >> 4, z >> 4)
                && manager.table().isCraft(world.getType(x, helm.getY() + Cells.y(turned), z))) {
                still.add(turned);
            }
        }
        cells = still.toLongArray();
    }

    @Override
    public boolean step(long deadline) {
        terrain.beginTick();
        try {
            while (step != Step.FINISHED) {
                boolean moreNow = switch (step) {
                    case FIND -> find(deadline);
                    case READ -> read(deadline);
                    case PROTECTION -> askProtection(deadline);
                    case MEASURE -> measure(deadline);
                    case PREPARE -> prepare();
                    case DRAW -> draw(deadline);
                    case LIFT -> lift(deadline);
                    case FINISHED -> true;
                };
                if (!moreNow) {
                    return false;
                }
            }
        } catch (Refused refused) {
            abandon(refused.refusal);
        }
        return true;
    }

    private void abandon(Refusal refusal) {
        step = Step.FINISHED;
        if (craft != null) {
            craft.view.remove();
            manager.forget(craft);
        }
        manager.unlock(this);
        done.accept(refusal);
    }

    @Override
    public void failed(RuntimeException error) {
        if (craft != null && craft.record.state == State.ACTIVE) {
            // Blocks may already be gone. Put them back where they were.
            craft.phase = Craft.Phase.ACTIVE;
            manager.unlock(this);
            manager.dockAt(craft, origin);
            done.accept(new Refusal("changed"));
            return;
        }
        abandon(new Refusal("changed"));
    }

    private boolean find(long deadline) {
        switch (detector.run(deadline)) {
            case RUNNING -> {
                return false;
            }
            case TOO_BIG -> throw new Refused("too-big", "max", type.maxBlocks(), "type", type.id());
            case FOUND -> cells = detector.cells();
        }
        detector = null;
        step = Step.READ;
        return true;
    }

    private boolean read(long deadline) {
        if (data == null) {
            if (cells.length < type.minBlocks()) {
                throw new Refused("too-small", "count", cells.length, "min", type.minBlocks(), "type", type.id());
            }
            if (cells.length > type.maxBlocks()) {
                throw new Refused("too-big", "max", type.maxBlocks(), "type", type.id());
            }
            if (cells[0] != 0) {
                throw new Refused("changed");
            }
            if (inspectOnly) {
                step = Step.FINISHED;
                done.accept(cells);
                return true;
            }
            data = new BlockData[cells.length];
        }
        while (next < cells.length) {
            data[next] = block(next).getBlockData();
            next++;
            if ((next & 63) == 0 && Job.outOfTime(deadline)) {
                return false;
            }
        }
        checkRules();
        step = Step.PROTECTION;
        return true;
    }

    private Block block(int i) {
        return helm.getRelative(Cells.x(cells[i]), Cells.y(cells[i]), Cells.z(cells[i]));
    }

    private void checkRules() {
        Map<Material, Integer> counts = new HashMap<>();
        for (BlockData block : data) {
            counts.merge(block.getMaterial(), 1, Integer::sum);
        }
        for (Material material : counts.keySet()) {
            if (type.forbidden().contains(material)) {
                throw new Refused("forbidden-block", "type", type.id(), "block", label(material));
            }
        }
        for (CraftType.Requirement requirement : type.required()) {
            int count = 0;
            for (Material material : requirement.blocks()) {
                count += counts.getOrDefault(material, 0);
            }
            double share = 100.0 * count / cells.length;
            if (share < requirement.percent()) {
                throw new Refused("missing-blocks", "type", type.id(), "block", requirement.label(),
                    "percent", Math.round(requirement.percent()), "share", (int) share);
            }
        }
    }

    private static String label(Material material) {
        return material.name().toLowerCase(Locale.ROOT).replace('_', ' ');
    }

    private boolean askProtection(long deadline) {
        origin = new Site(world.getUID(), helm.getX(), helm.getY(), helm.getZ(), 0, System.currentTimeMillis());
        if (player != null && manager.settings().probe()) {
            if (protection == null) {
                protection = new Protection(world, origin, cells, player);
            }
            switch (protection.run(deadline)) {
                case RUNNING -> {
                    return false;
                }
                case DENIED -> throw new Refused("protected");
                case ALLOWED -> protection = null;
            }
        }
        step = Step.MEASURE;
        return true;
    }

    private boolean measure(long deadline) {
        hull = new Hull(cells);
        BoundingBox box = new BoundingBox(
            helm.getX() + hull.minX, helm.getY() + hull.minY, helm.getZ() + hull.minZ,
            helm.getX() + hull.maxX + 1, helm.getY() + hull.maxY + 1, helm.getZ() + hull.maxZ + 1);
        if (!world.getNearbyEntities(box.clone().expand(0.1), e -> e instanceof Hanging hanging
            && attachedToCraft(hanging)).isEmpty()) {
            throw new Refused("hanging");
        }
        BitSet opaque = new BitSet(cells.length);
        for (int i = 0; i < cells.length; i++) {
            opaque.set(i, data[i].getMaterial().isOccluding());
        }
        visible = hull.visible(opaque);
        if (visible.length > manager.settings().visibleBlocks()) {
            throw new Refused("too-many-visible", "count", visible.length, "max", manager.settings().visibleBlocks());
        }
        step = Step.PREPARE;
        return !Job.outOfTime(deadline);
    }

    private boolean prepare() {
        Drive drive = type.drive();
        int water = drive.floats() ? waterLevel() : Integer.MIN_VALUE;
        if (drive.floats() && water == Integer.MIN_VALUE) {
            throw new Refused("no-water", "type", type.id());
        }
        double pivotX = (hull.minX + hull.maxX + 1) / 2.0;
        double pivotY = hull.minY;
        double pivotZ = (hull.minZ + hull.maxZ + 1) / 2.0;
        RailTrack track = null;
        double clearance = 0;
        if (drive == Drive.RAIL) {
            track = findTrack(pivotX, pivotZ);
            RailTrack.Point under = track.at(terrain, 0);
            pivotX = under.x() - helm.getX();
            pivotZ = under.z() - helm.getZ();
            clearance = helm.getY() + pivotY - under.y();
        }
        double draught = drive.floats() ? water + SURFACE - pivotY : 0;
        Body body = new Body(hull, drive, pivotX, pivotY, pivotZ, forward, draught);
        Motion motion = new Motion(helm.getX() + pivotX, helm.getY() + pivotY, helm.getZ() + pivotZ, forward);
        // Not resting on anything until the first tick has looked.
        motion.airborne = drive == Drive.LAND || drive == Drive.PLANE;
        Surroundings surroundings = new Surroundings(terrain);
        Driver driver = new Driver(type.performance(), body, surroundings, track, clearance);

        CraftRecord record = known != null ? known
            : new CraftRecord(UUID.randomUUID(), owner, ownerName, type.id(), name);
        if (!new CraftLaunchEvent(record.id, record.owner, type.id(), helm.getLocation()).callEvent()) {
            throw new Refused("refused");
        }
        CraftView view = new CraftView(world, manager.mover(), hull, data, visible,
            new Vector3f((float) pivotX, (float) pivotY, (float) pivotZ), forward, manager.settings().viewRange());
        craft = new Craft(record, type, world, hull, new Blocks(cells, data),
            new Vector3d(pivotX, pivotY, pivotZ), forward,
            drive.floats() ? hull.drySpaces(water) : new long[0], water, motion, driver, surroundings, view);
        for (long cell : cells) {
            if (manager.lockedByOther(null, world,
                helm.getX() + Cells.x(cell), helm.getY() + Cells.y(cell), helm.getZ() + Cells.z(cell))) {
                // Another launch or dock got to these blocks first.
                craft = null;
                throw new Refused("busy");
            }
        }
        manager.lock(this, craft, origin);
        view.begin(motion);
        step = Step.DRAW;
        return true;
    }

    private boolean attachedToCraft(Hanging hanging) {
        Block behind = hanging.getLocation().getBlock().getRelative(hanging.getAttachedFace());
        return hull.indexOf(behind.getX() - helm.getX(), behind.getY() - helm.getY(), behind.getZ() - helm.getZ()) >= 0;
    }

    private int waterLevel() {
        int level = Integer.MIN_VALUE;
        for (long cell : cells) {
            int y = Cells.y(cell);
            if (y <= level) {
                continue;
            }
            for (int side = 0; side < 4; side++) {
                int x = Cells.x(cell) + (side == 0 ? 1 : side == 1 ? -1 : 0);
                int z = Cells.z(cell) + (side == 2 ? 1 : side == 3 ? -1 : 0);
                if (hull.indexOf(x, y, z) < 0
                    && terrain.kind(helm.getX() + x, helm.getY() + y, helm.getZ() + z) == Kind.WATER) {
                    level = y;
                    break;
                }
            }
        }
        return level;
    }

    /** The rail nearest the middle of the craft, at its lowest level or up to two blocks below. */
    private RailTrack findTrack(double middleX, double middleZ) {
        RailTrack best = null;
        double bestDistance = Double.MAX_VALUE;
        for (int y = hull.minY; y >= hull.minY - 2 && best == null; y--) {
            for (int x = hull.minX; x <= hull.maxX; x++) {
                for (int z = hull.minZ; z <= hull.maxZ; z++) {
                    double distance = Math.hypot(x + 0.5 - middleX, z + 0.5 - middleZ);
                    if (distance >= bestDistance) {
                        continue;
                    }
                    RailTrack track = RailTrack.start(terrain, helm.getX() + x, helm.getY() + y, helm.getZ() + z,
                        Heading.forwardX(forward), Heading.forwardZ(forward));
                    if (track != null && alongForward(track)) {
                        best = track;
                        bestDistance = distance;
                    }
                }
            }
        }
        if (best == null) {
            throw new Refused("no-rail", "type", type.id());
        }
        return best;
    }

    private boolean alongForward(RailTrack track) {
        RailTrack.Point a = track.at(terrain, -0.25);
        RailTrack.Point b = track.at(terrain, 0.25);
        return (b.x() - a.x()) * Heading.forwardX(forward) + (b.z() - a.z()) * Heading.forwardZ(forward) > 0.3;
    }

    private boolean draw(long deadline) {
        while (craft.view.spawnNext()) {
            if (Job.outOfTime(deadline)) {
                return false;
            }
        }
        liftBlockEntities();
        next = 0;
        step = Step.LIFT;
        return true;
    }

    /**
     * Takes every block with data out of the world at once. From here until the craft docks, the record is
     * the only copy, so it goes to disk now.
     */
    private void liftBlockEntities() {
        Payload payload = Payload.empty();
        List<Integer> withData = new ArrayList<>();
        for (int i = 0; i < cells.length; i++) {
            Block block = block(i);
            if (block.getType() != data[i].getMaterial()) {
                throw new Refused("changed");
            }
            if (manager.table().holdsData(data[i].getMaterial())) {
                withData.add(i);
                craft.blocks.tiles.put(i, block.getState());
            }
        }
        if (withData.size() > manager.settings().blockEntities()) {
            throw new Refused("too-many-block-entities",
                "count", withData.size(), "max", manager.settings().blockEntities());
        }
        for (int i : withData) {
            payload.tiles().put(i, BlockEntities.save(block(i)));
        }

        CraftRecord record = craft.record;
        if (known != null) {
            record.rebase(known.site().quarters());
        }
        craft.blocks.describe(record);
        record.type = type.id();
        record.name = name;
        long oldest = System.currentTimeMillis() - manager.settings().keepMillis();
        record.sites.removeIf(s -> s.time() < oldest || s.x() == origin.x() && s.y() == origin.y()
            && s.z() == origin.z() && s.world().equals(origin.world()));
        record.sites.addFirst(origin);
        record.payload = payload;
        record.state = State.ACTIVE;
        manager.store().save(record);

        for (int i : withData) {
            BlockEntities.empty(block(i));
        }
        for (int i : withData) {
            remove(i);
        }
    }

    private void remove(int i) {
        block(i).setBlockData(craft.underWater(cells[i]) ? manager.water() : manager.air(), false);
    }

    private boolean lift(long deadline) {
        while (next < cells.length) {
            if (!craft.blocks.tiles.containsKey(next)) {
                remove(next);
            }
            next++;
            if ((next & 15) == 0 && Job.outOfTime(deadline)) {
                return false;
            }
        }
        for (long cell : craft.dry) {
            Block block = helm.getRelative(Cells.x(cell), Cells.y(cell), Cells.z(cell));
            if (block.getType().isAir()) {
                block.setBlockData(manager.water(), false);
            }
        }
        step = Step.FINISHED;
        manager.unlock(this);
        manager.activate(craft);
        done.accept(craft);
        return true;
    }
}
