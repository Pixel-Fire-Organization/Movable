package dev.pixelfire.movable.craft;

import dev.pixelfire.movable.core.geom.Cells;
import dev.pixelfire.movable.core.store.CraftRecord.Site;
import dev.pixelfire.movable.event.ProtectionProbeEvent;
import it.unimi.dsi.fastutil.longs.Long2LongMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import org.bukkit.World;
import org.bukkit.entity.Player;

/** Asks other plugins about the top and bottom block of every column of a craft, in slices. */
final class Protection {
    enum Answer { RUNNING, ALLOWED, DENIED }

    private final World world;
    private final Site site;
    private final Player player;
    private final LongArrayList asked = new LongArrayList();
    private int next;

    Protection(World world, Site site, long[] cells, Player player) {
        this.world = world;
        this.site = site;
        this.player = player;
        Long2LongOpenHashMap lowest = new Long2LongOpenHashMap();
        Long2LongOpenHashMap highest = new Long2LongOpenHashMap();
        for (long cell : cells) {
            long column = Cells.pack(Cells.x(cell), 0, Cells.z(cell));
            if (!lowest.containsKey(column) || Cells.y(lowest.get(column)) > Cells.y(cell)) {
                lowest.put(column, cell);
            }
            if (!highest.containsKey(column) || Cells.y(highest.get(column)) < Cells.y(cell)) {
                highest.put(column, cell);
            }
        }
        for (Long2LongMap.Entry column : lowest.long2LongEntrySet()) {
            asked.add(column.getLongValue());
            long top = highest.get(column.getLongKey());
            if (top != column.getLongValue()) {
                asked.add(top);
            }
        }
    }

    Answer run(long deadline) {
        while (next < asked.size()) {
            if (!new ProtectionProbeEvent(Blocks.at(world, site, asked.getLong(next++)), player).callEvent()) {
                return Answer.DENIED;
            }
            if (Job.outOfTime(deadline)) {
                return next < asked.size() ? Answer.RUNNING : Answer.ALLOWED;
            }
        }
        return Answer.ALLOWED;
    }
}
