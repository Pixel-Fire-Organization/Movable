package dev.pixelfire.movable.craft;

import dev.pixelfire.movable.core.geom.Cells;
import dev.pixelfire.movable.core.motion.Motion;
import dev.pixelfire.movable.core.store.CraftRecord.Site;
import dev.pixelfire.movable.event.CraftDockEvent;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.joml.Vector3d;

/** Turns an active craft back into blocks: find a clear spot, ask, place, then remove the drawing. */
final class Dock implements Job {
    private enum Step { SEARCH, PROTECTION, PLACE, FINISHED }

    private final CraftManager manager;
    private final Craft craft;
    private final Player player;
    private final Consumer<Refusal> done;
    private final List<Site> candidates;
    private final boolean forced;
    private Step step = Step.SEARCH;
    private int candidate;
    private int next;
    private Site site;
    private Protection protection;

    /**
     * @param fixed put the craft exactly here without asking, or null to search around where it is
     * @param player who is asked for when checking protection; without one only {@code fixed} may be used
     * @param done receives null when docked
     */
    Dock(CraftManager manager, Craft craft, Player player, Site fixed, Consumer<Refusal> done) {
        this.manager = manager;
        this.craft = craft;
        this.player = player;
        this.done = done;
        this.forced = fixed != null;
        this.candidates = forced ? List.of(fixed) : around(craft.nearestSite(), manager.settings().searchRadius());
    }

    /** Nearby positions, closest first, preferring up over down. */
    static List<Site> around(Site from, int radius) {
        record Spot(Site site, double distance) {
        }

        List<Spot> spots = new ArrayList<>();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dy = -radius; dy <= radius; dy++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    spots.add(new Spot(
                        new Site(from.world(), from.x() + dx, from.y() + dy, from.z() + dz, from.quarters(), from.time()),
                        dx * dx + dz * dz + dy * dy + (dy < 0 ? 0.5 : 0)));
                }
            }
        }
        spots.sort(Comparator.comparingDouble(Spot::distance));
        return spots.stream().map(Spot::site).toList();
    }

    @Override
    public boolean step(long deadline) {
        if (craft.phase == Craft.Phase.GONE) {
            // Docked or stowed another way while this was waiting its turn.
            return true;
        }
        while (step != Step.FINISHED) {
            boolean moreNow = switch (step) {
                case SEARCH -> search(deadline);
                case PROTECTION -> askProtection(deadline);
                case PLACE -> place(deadline);
                case FINISHED -> true;
            };
            if (!moreNow) {
                return false;
            }
        }
        return true;
    }

    @Override
    public void failed(RuntimeException error) {
        // The record on disk still holds everything, so stowing loses nothing.
        manager.unlock(this);
        manager.stow(craft);
        done.accept(new Refusal("stowed", "name", craft.record.name));
        step = Step.FINISHED;
    }

    private void giveUp(String reason) {
        step = Step.FINISHED;
        craft.phase = Craft.Phase.ACTIVE;
        done.accept(new Refusal(reason));
    }

    private boolean search(long deadline) {
        if (forced) {
            site = candidates.getFirst();
            startPlacing();
            return true;
        }
        while (candidate < candidates.size()) {
            Site spot = candidates.get(candidate);
            while (next < craft.blocks.cells.length) {
                if (!clear(spot, craft.blocks.cells[next])) {
                    break;
                }
                next++;
                if ((next & 63) == 0 && Job.outOfTime(deadline)) {
                    return false;
                }
            }
            if (next == craft.blocks.cells.length) {
                site = spot;
                next = 0;
                step = Step.PROTECTION;
                return true;
            }
            next = 0;
            candidate++;
            if (Job.outOfTime(deadline)) {
                return candidate == candidates.size();
            }
        }
        giveUp("no-room");
        return true;
    }

    private boolean clear(Site spot, long cell) {
        long turned = Cells.turn(cell, spot.quarters());
        int x = spot.x() + Cells.x(turned);
        int y = spot.y() + Cells.y(turned);
        int z = spot.z() + Cells.z(turned);
        return y >= craft.world.getMinHeight() && y < craft.world.getMaxHeight()
            && craft.world.isChunkLoaded(x >> 4, z >> 4)
            && Blocks.replaceable(craft.world.getBlockAt(x, y, z))
            && !manager.lockedByOther(craft, craft.world, x, y, z)
            && !manager.occupiedByOther(craft, x + 0.5, y + 0.5, z + 0.5);
    }

    private boolean askProtection(long deadline) {
        if (manager.settings().probe()) {
            if (protection == null) {
                protection = new Protection(craft.world, site, craft.blocks.cells, player);
            }
            switch (protection.run(deadline)) {
                case RUNNING -> {
                    return false;
                }
                case DENIED -> {
                    giveUp("protected");
                    return true;
                }
                case ALLOWED -> protection = null;
            }
        }
        Location helm = new Location(craft.world, site.x(), site.y(), site.z());
        if (!new CraftDockEvent(craft.record.id, craft.record.owner, craft.type.id(), helm).callEvent()) {
            giveUp("no-room");
            return true;
        }
        startPlacing();
        return true;
    }

    private void startPlacing() {
        if (!forced) {
            // Asking takes time, in which someone may have built here or another craft docked.
            for (long cell : craft.blocks.cells) {
                if (!clear(site, cell)) {
                    giveUp("no-room");
                    return;
                }
            }
        }
        craft.cargo.closeAll();
        manager.lock(this, craft, site);
        // Should the server stop half way, this tells recovery where to look and where to finish.
        manager.checkpoint(craft, site);
        next = 0;
        step = Step.PLACE;
    }

    /** Plain blocks first, so that whatever hangs on them is supported when it arrives. */
    private boolean place(long deadline) {
        int count = craft.blocks.cells.length;
        while (next < 2 * count) {
            int i = next % count;
            boolean late = next >= count;
            if (craft.blocks.tiles.containsKey(i) == late) {
                craft.blocks.place(i, craft.world, site);
            }
            next++;
            if ((next & 15) == 0 && Job.outOfTime(deadline)) {
                return false;
            }
        }
        for (long cell : craft.dry) {
            Block block = Blocks.at(craft.world, site, cell);
            if (block.getType() == Material.WATER) {
                block.setBlockData(manager.air(), false);
            }
        }
        settle();
        step = Step.FINISHED;
        manager.unlock(this);
        manager.docked(craft, site);
        done.accept(null);
        return true;
    }

    /** Moves the craft's pose onto the grid so that riders get off where the blocks now are. */
    private void settle() {
        Vector3d pivot = new Vector3d(craft.pivot).sub(0.5, 0, 0.5)
            .rotateY(Math.toRadians(-90.0 * site.quarters())).add(site.x() + 0.5, site.y(), site.z() + 0.5);
        Motion m = craft.motion;
        m.x = pivot.x;
        m.y = pivot.y;
        m.z = pivot.z;
        m.heading = craft.baseHeading + 90f * site.quarters();
        m.pitch = 0;
        m.speed = 0;
        m.climbSpeed = 0;
    }
}
