package dev.pixelfire.movable.craft;

import dev.pixelfire.movable.config.CraftType;
import dev.pixelfire.movable.core.geom.Cells;
import dev.pixelfire.movable.core.geom.Heading;
import dev.pixelfire.movable.core.geom.Hull;
import dev.pixelfire.movable.core.geom.VoxelRay;
import dev.pixelfire.movable.core.motion.Controls;
import dev.pixelfire.movable.core.motion.Driver;
import dev.pixelfire.movable.core.motion.Motion;
import dev.pixelfire.movable.core.store.CraftRecord;
import dev.pixelfire.movable.core.store.CraftRecord.Site;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.joml.Matrix3d;
import org.joml.Vector3d;

/**
 * A craft that is out of the world, or on its way in or out.
 *
 * <p>Three sets of coordinates are used. <em>Cells</em> are blocks counted from the helm, as they stood at
 * launch. <em>Places</em> are measured from the pivot with the craft's forward along +Z. World coordinates
 * follow from a place and the current {@link Motion}.
 */
public final class Craft {
    enum Phase { LAUNCHING, ACTIVE, DOCKING, GONE }

    final CraftRecord record;
    final CraftType type;
    final World world;
    final Hull hull;
    final Blocks blocks;
    /** Pivot in cell coordinates. */
    final Vector3d pivot;
    /** Heading the craft was launched at. */
    final float baseHeading;
    /** Spaces the plugin keeps dry when docked in water. */
    final long[] dry;
    /** Highest cell level that is under water, or a very low number. */
    final int waterLevel;
    final Motion motion;
    final Driver driver;
    final Surroundings surroundings;
    /** From the pivot to the farthest corner. */
    private final double radius;
    final CraftView view;
    final Cargo cargo;
    final List<Rider> riders = new ArrayList<>();

    Phase phase = Phase.LAUNCHING;
    UUID pilot;
    /** Who last had the controls, for asking protection plugins after they let go. */
    UUID lastPilot;
    /** Used when there is no pilot. Null, the default, lets the craft come to rest and dock itself. */
    Controls remote;
    int idleTicks;
    int nextFuelSearch;
    int hudQuietUntil;
    long ticketChunk;
    boolean hasTicket;

    Craft(CraftRecord record, CraftType type, World world, Hull hull, Blocks blocks, Vector3d pivot,
          float baseHeading, long[] dry, int waterLevel, Motion motion, Driver driver, Surroundings surroundings,
          CraftView view) {
        this.record = record;
        this.type = type;
        this.world = world;
        this.hull = hull;
        this.blocks = blocks;
        this.pivot = pivot;
        this.baseHeading = baseHeading;
        this.dry = dry;
        this.waterLevel = waterLevel;
        this.motion = motion;
        this.driver = driver;
        this.surroundings = surroundings;
        this.view = view;
        this.radius = Math.sqrt(
            square(Math.max(hull.maxX + 1 - pivot.x, pivot.x - hull.minX))
                + square(Math.max(hull.maxZ + 1 - pivot.z, pivot.z - hull.minZ)) + square(hull.height()));
        this.cargo = new Cargo(this);
    }

    public CraftRecord record() {
        return record;
    }

    public CraftType type() {
        return type;
    }

    public World world() {
        return world;
    }

    public Motion motion() {
        return motion;
    }

    public int visibleBlocks() {
        return view.size();
    }

    public Entity clickBox() {
        return view.clickBox();
    }

    public List<Entity> aboard() {
        return riders.stream().map(r -> r.entity).toList();
    }

    public boolean isActive() {
        return phase == Phase.ACTIVE;
    }

    public UUID pilot() {
        return pilot;
    }

    /** Drives the craft while it has no pilot, for tests and other plugins. Null lets it dock itself. */
    public void remoteControls(Controls controls) {
        remote = controls;
    }

    /** Whether this player may pilot and dock the craft. */
    public boolean mayUse(Player player) {
        return player.getUniqueId().equals(record.owner) || record.trusted.contains(player.getUniqueId())
            || player.hasPermission("movable.bypass.owner");
    }

    private static double square(double value) {
        return value * value;
    }

    double radius() {
        return radius;
    }

    /** Whether the craft is out of the world and takes up room of its own. */
    boolean isAfloat() {
        return phase == Phase.ACTIVE || phase == Phase.DOCKING;
    }

    /** Whether one of the craft's blocks is at this point of the world. Pitch is ignored, as in all collisions. */
    boolean occupies(double x, double y, double z) {
        double dy = y - motion.y;
        if (dy < 0 || dy >= hull.height()) {
            return false;
        }
        double turn = Math.toRadians(motion.heading - baseHeading);
        double sin = Math.sin(turn);
        double cos = Math.cos(turn);
        double dx = x - motion.x;
        double dz = z - motion.z;
        return hull.indexOf((int) Math.floor(dx * cos + dz * sin + pivot.x), (int) Math.floor(dy + pivot.y),
            (int) Math.floor(dz * cos - dx * sin + pivot.z)) >= 0;
    }

    /** Blocks per second over ground and up or down. */
    public double speed() {
        return Math.hypot(motion.speed, motion.climbSpeed) * 20;
    }

    private Matrix3d turned() {
        return new Matrix3d().rotateY(Math.toRadians(-motion.heading)).rotateX(Math.toRadians(motion.pitch));
    }

    Vector3d toWorld(Vector3d place) {
        return turned().transform(new Vector3d(place)).add(motion.x, motion.y, motion.z);
    }

    Vector3d toPlace(double x, double y, double z) {
        return turned().transpose().transform(new Vector3d(x, y, z).sub(motion.x, motion.y, motion.z));
    }

    /** Place of a point given in cell coordinates. */
    Vector3d placeOf(double cellX, double cellY, double cellZ) {
        return new Vector3d(cellX, cellY, cellZ).sub(pivot).rotateY(Math.toRadians(baseHeading));
    }

    private Vector3d toCell(Vector3d place) {
        return new Vector3d(place).rotateY(Math.toRadians(-baseHeading)).add(pivot);
    }

    /** The block of this craft that someone is looking at, or -1. Their own seat does not get in the way. */
    int lookedAt(Location eye, double reach, int seat) {
        Vector3d from = toCell(toPlace(eye.getX(), eye.getY(), eye.getZ()));
        org.bukkit.util.Vector look = eye.getDirection();
        Vector3d towards = toCell(toPlace(eye.getX() + look.getX(), eye.getY() + look.getY(), eye.getZ() + look.getZ()))
            .sub(from);
        return VoxelRay.cast(hull, from.x, from.y, from.z, towards.x, towards.y, towards.z, reach, seat);
    }

    /** Whether something with its feet here would be standing on or in the craft. */
    boolean carries(double x, double y, double z) {
        Vector3d at = toCell(toPlace(x, y, z));
        int cx = (int) Math.floor(at.x);
        int cz = (int) Math.floor(at.z);
        // A little above, so that feet resting on a block count as being in the space above it.
        int cy = (int) Math.floor(at.y + 0.1);
        return hull.indexOf(cx, cy, cz) >= 0 || hull.indexOf(cx, cy - 1, cz) >= 0 || hull.indexOf(cx, cy - 2, cz) >= 0;
    }

    /** The craft's present position rounded to whole blocks and quarter turns. */
    Site nearestSite() {
        int quarters = Heading.quarters(motion.heading - baseHeading);
        double turn = Math.toRadians(-90.0 * quarters);
        Vector3d helm = new Vector3d(0.5, 0, 0.5).sub(pivot).rotateY(turn);
        return new Site(world.getUID(),
            (int) Math.floor(motion.x + helm.x + 1.0e-6),
            (int) Math.round(motion.y + helm.y - 1.0e-6),
            (int) Math.floor(motion.z + helm.z + 1.0e-6),
            quarters, System.currentTimeMillis());
    }

    Location location() {
        return new Location(world, motion.x, motion.y, motion.z);
    }

    Rider rider(Entity entity) {
        for (Rider rider : riders) {
            if (rider.entity.equals(entity)) {
                return rider;
            }
        }
        return null;
    }

    /** Spreads the updates of large crafts over different ticks. */
    int tickOffset() {
        return record.id.hashCode() & 0xFF;
    }

    boolean underWater(long cell) {
        return Cells.y(cell) <= waterLevel;
    }
}
