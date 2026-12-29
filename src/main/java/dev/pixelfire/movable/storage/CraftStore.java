package dev.pixelfire.movable.storage;

import dev.pixelfire.movable.core.geom.Cells;
import dev.pixelfire.movable.core.store.CraftCodec;
import dev.pixelfire.movable.core.store.CraftRecord;
import dev.pixelfire.movable.core.store.CraftRecord.Site;
import dev.pixelfire.movable.core.store.CraftRecord.State;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import org.bukkit.block.Block;

/** Every known craft, in memory and on disk. Used from the main thread; only file writing happens elsewhere. */
public final class CraftStore {
    private static final String SUFFIX = ".craft";

    private record Helm(UUID world, long position) {
    }

    /** World positions a docked craft covers. */
    private record Area(CraftRecord record, UUID world, int[] min, int[] max, LongOpenHashSet cells) {
        boolean covers(int x, int y, int z) {
            return x >= min[0] && x <= max[0] && y >= min[1] && y <= max[1] && z >= min[2] && z <= max[2]
                && cells.contains(Cells.pack(x, y, z));
        }
    }

    private final Path folder;
    private final Logger log;
    private final ExecutorService writer = Executors.newSingleThreadExecutor(
        Thread.ofPlatform().name("Movable storage").factory());
    private final Map<UUID, CraftRecord> records = new LinkedHashMap<>();
    private final Map<Helm, CraftRecord> helms = new HashMap<>();
    private final Map<UUID, Area> areas = new HashMap<>();

    public CraftStore(Path folder, Logger log) {
        this.folder = folder;
        this.log = log;
    }

    public void load() throws IOException {
        Files.createDirectories(folder);
        try (DirectoryStream<Path> files = Files.newDirectoryStream(folder, "*" + SUFFIX)) {
            for (Path file : files) {
                try (InputStream in = new GZIPInputStream(Files.newInputStream(file))) {
                    CraftRecord record = CraftCodec.decode(in.readAllBytes());
                    records.put(record.id, record);
                    index(record);
                } catch (IOException e) {
                    // Left where it is so an administrator can look at it.
                    log.log(Level.SEVERE, "Cannot read craft file " + file, e);
                }
            }
        }
    }

    public Collection<CraftRecord> all() {
        return Collections.unmodifiableCollection(records.values());
    }

    public CraftRecord get(UUID id) {
        return records.get(id);
    }

    /** The docked craft whose helm is this block, or null. */
    public CraftRecord byHelm(Block block) {
        return helms.get(new Helm(block.getWorld().getUID(), Cells.pack(block.getX(), block.getY(), block.getZ())));
    }

    /** The docked craft this block is part of, or null. */
    public CraftRecord covering(UUID world, int x, int y, int z) {
        for (Area area : areas.values()) {
            if (area.world.equals(world) && area.covers(x, y, z)) {
                return area.record;
            }
        }
        return null;
    }

    /** Takes the record's current state as the truth, in memory and on disk. */
    public void save(CraftRecord record) {
        records.put(record.id, record);
        index(record);
        byte[] bytes = CraftCodec.encode(record);
        Path file = file(record.id);
        writer.execute(() -> write(file, bytes));
    }

    /** Forgets the block data of crafts that docked before this time: the world has them by now. */
    public void dropPayloadsBefore(long time) {
        for (CraftRecord record : records.values()) {
            if (record.state == State.DOCKED && record.payload != null && record.site().time() < time) {
                record.payload = null;
                save(record);
            }
        }
    }

    public void delete(CraftRecord record) {
        records.remove(record.id);
        unindex(record);
        Path file = file(record.id);
        writer.execute(() -> {
            try {
                Files.deleteIfExists(file);
            } catch (IOException e) {
                log.log(Level.SEVERE, "Cannot delete craft file " + file, e);
            }
        });
    }

    /** Waits for everything saved so far to reach the disk. */
    public void close() {
        writer.shutdown();
        try {
            if (!writer.awaitTermination(30, TimeUnit.SECONDS)) {
                log.severe("Craft files were still being written after 30 seconds. Some crafts may be out of date.");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void index(CraftRecord record) {
        unindex(record);
        if (record.state != State.DOCKED) {
            return;
        }
        Site site = record.site();
        helms.put(new Helm(site.world(), Cells.pack(site.x(), site.y(), site.z())), record);
        int[] min = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE};
        int[] max = {Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
        LongOpenHashSet cells = new LongOpenHashSet(record.cells.length);
        for (long cell : record.cells) {
            long turned = Cells.turn(cell, site.quarters());
            int[] at = {site.x() + Cells.x(turned), site.y() + Cells.y(turned), site.z() + Cells.z(turned)};
            for (int axis = 0; axis < 3; axis++) {
                min[axis] = Math.min(min[axis], at[axis]);
                max[axis] = Math.max(max[axis], at[axis]);
            }
            cells.add(Cells.pack(at[0], at[1], at[2]));
        }
        areas.put(record.id, new Area(record, site.world(), min, max, cells));
    }

    private void unindex(CraftRecord record) {
        helms.values().removeIf(other -> other.id.equals(record.id));
        areas.remove(record.id);
    }

    private Path file(UUID id) {
        return folder.resolve(id + SUFFIX);
    }

    private void write(Path file, byte[] bytes) {
        Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
        try {
            try (OutputStream out = new GZIPOutputStream(Files.newOutputStream(temporary))) {
                out.write(bytes);
            }
            Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            log.log(Level.SEVERE, "Cannot write craft file " + file, e);
        }
    }
}
