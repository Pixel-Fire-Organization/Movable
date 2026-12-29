package dev.pixelfire.movable.craft;

import dev.pixelfire.movable.core.geom.Cells;
import dev.pixelfire.movable.core.geom.Hull;
import dev.pixelfire.movable.core.motion.Motion;
import dev.pixelfire.movable.world.EntityMover;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * What players see of an active craft: one block display per visible block, all riding one invisible root.
 *
 * <p>Displays sit at the craft's pivot and carry their place in the craft as a fixed transformation, so
 * moving the root moves them all and turning each one swings it round the pivot. One interaction entity
 * covers the craft to receive clicks.
 */
final class CraftView {
    private final World world;
    private final EntityMover mover;
    private final Hull hull;
    private final BlockData[] data;
    private final int[] visible;
    private final Vector3f pivot;
    private final Quaternionf unturn;
    private final float viewRange;
    private final BlockDisplay[] displays;
    private int[] displayOf;
    private ItemDisplay root;
    private Interaction clickBox;
    private int spawned;
    private int smoothing = 2;
    private double x;
    private double y;
    private double z;
    private float heading = Float.NaN;
    private float pitch;

    CraftView(World world, EntityMover mover, Hull hull, BlockData[] data, int[] visible,
              Vector3f pivot, float baseHeading, float viewRange) {
        this.world = world;
        this.mover = mover;
        this.hull = hull;
        this.data = data;
        this.visible = visible;
        this.pivot = pivot;
        this.unturn = new Quaternionf().rotateY((float) Math.toRadians(baseHeading));
        this.viewRange = viewRange;
        this.displays = new BlockDisplay[visible.length];
    }

    int size() {
        return visible.length;
    }

    void begin(Motion m) {
        remove();
        x = m.x;
        y = m.y;
        z = m.z;
        heading = m.heading;
        pitch = m.pitch;
        Location at = new Location(world, x, y, z);
        root = world.spawn(at, ItemDisplay.class, e -> {
            e.setPersistent(false);
            e.setTeleportDuration(smoothing);
        });
        double width = 2 * Math.hypot(
            Math.max(hull.maxX + 1 - pivot.x, pivot.x - hull.minX), Math.max(hull.maxZ + 1 - pivot.z, pivot.z - hull.minZ));
        clickBox = world.spawn(at, Interaction.class, e -> {
            e.setPersistent(false);
            e.setInteractionWidth((float) width);
            e.setInteractionHeight(hull.height());
        });
        root.addPassenger(clickBox);
    }

    /** Adds one more block. Returns false when all are there. */
    boolean spawnNext() {
        if (spawned == visible.length) {
            return false;
        }
        int cell = visible[spawned];
        BlockDisplay display = world.spawn(new Location(world, x, y, z, heading, pitch), BlockDisplay.class, e -> {
            e.setPersistent(false);
            e.setBlock(data[cell]);
            e.setTeleportDuration(smoothing);
            e.setViewRange(viewRange);
            long at = hull.cell(cell);
            Vector3f offset = new Vector3f(Cells.x(at), Cells.y(at), Cells.z(at)).sub(pivot).rotate(unturn);
            e.setTransformation(new Transformation(offset, unturn, new Vector3f(1), new Quaternionf()));
        });
        displays[spawned++] = display;
        root.addPassenger(display);
        return true;
    }

    /** Shows the craft where it now is. Costs nothing when it has not moved. */
    void sync(Motion m) {
        if (m.x != x || m.y != y || m.z != z) {
            x = m.x;
            y = m.y;
            z = m.z;
            mover.move(root, x, y, z);
        }
        // Clients are told angles in 256ths of a turn; a smaller change would be sent to nobody.
        if (packed(m.heading) != packed(heading) || packed(m.pitch) != packed(pitch)) {
            heading = m.heading;
            pitch = m.pitch;
            for (int i = 0; i < spawned; i++) {
                displays[i].setRotation(heading, pitch);
            }
        }
    }

    private static int packed(float angle) {
        return (int) Math.floor(angle * 256f / 360f);
    }

    /** Ticks over which clients smooth each movement. */
    void smoothing(int ticks) {
        if (ticks == smoothing) {
            return;
        }
        smoothing = ticks;
        root.setTeleportDuration(ticks);
        for (int i = 0; i < spawned; i++) {
            displays[i].setTeleportDuration(ticks);
        }
    }

    int smoothing() {
        return smoothing;
    }

    void refresh(int cell) {
        if (displayOf == null) {
            displayOf = new int[hull.size()];
            for (int i = 0; i < visible.length; i++) {
                displayOf[visible[i]] = i + 1;
            }
        }
        int display = displayOf[cell] - 1;
        if (display >= 0 && display < spawned) {
            displays[display].setBlock(data[cell]);
        }
    }

    boolean owns(Entity entity) {
        return entity.equals(clickBox);
    }

    Entity clickBox() {
        return clickBox;
    }

    /** False when something else removed the entities. */
    boolean valid() {
        return root != null && root.isValid();
    }

    void remove() {
        for (int i = 0; i < spawned; i++) {
            displays[i].remove();
            displays[i] = null;
        }
        spawned = 0;
        if (clickBox != null) {
            clickBox.remove();
        }
        if (root != null) {
            root.remove();
        }
    }
}
