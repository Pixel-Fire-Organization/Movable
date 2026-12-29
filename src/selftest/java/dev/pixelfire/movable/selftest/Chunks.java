package dev.pixelfire.movable.selftest;

import dev.pixelfire.movable.core.motion.Motion;
import dev.pixelfire.movable.craft.Craft;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.scheduler.BukkitTask;

/**
 * Travelling into parts of the world that are not loaded, or do not exist yet, on a quiet server and on a
 * struggling one. The craft must wait where it has to, never make the server load a chunk on the spot, and
 * carry on by itself.
 */
final class Chunks extends TestKit implements Listener {
    private static final int START = 40;
    private static final int GOAL = 280;

    private int generated;
    private int onTheSpot;

    Chunks(SelfTestPlugin plugin) {
        super(plugin);
    }

    void run() throws Exception {
        sync(() -> {
            Bukkit.getPluginManager().registerEvents(this, plugin);
            return null;
        });
        plugin.scenario("flying into unloaded chunks", () -> fly(4000, true, false));
        plugin.scenario("flying into chunks that do not exist yet", () -> fly(4400, false, false));
        plugin.scenario("flying into unloaded chunks, server struggling", () -> fly(4800, true, true));
        plugin.scenario("flying into chunks that do not exist yet, server struggling", () -> fly(5200, false, true));
        plugin.scenario("driving into chunks that do not exist yet", () -> drive(5600, false));
        plugin.scenario("driving into chunks that do not exist yet, server struggling", () -> drive(6000, true));
        plugin.scenario("a train into unloaded chunks", this::train);
    }

    @EventHandler
    public void onChunk(ChunkLoadEvent event) {
        generated += event.isNewChunk() ? 1 : 0;
        List<StackWalker.StackFrame> stack = StackWalker.getInstance().walk(Stream::toList);
        // Asking in the background can complete a chunk that is already in memory. Anything else makes the server wait.
        if (stack.stream().anyMatch(f -> f.getClassName().startsWith("dev.pixelfire.movable.craft."))
            && stack.stream().noneMatch(f -> f.getMethodName().equals("getChunkAtAsync"))) {
            onTheSpot++;
        }
    }

    /** Generates the way ahead, then lets the server forget it. */
    private void generateAndUnload(int x) throws Exception {
        List<CompletableFuture<?>> all = new ArrayList<>();
        for (int cx = (x >> 4) - 2; cx <= (x >> 4) + 2; cx++) {
            for (int cz = START >> 4; cz <= (GOAL >> 4) + 6; cz++) {
                int fx = cx;
                int fz = cz;
                all.add(sync(() -> world.getChunkAtAsync(fx, fz)));
            }
        }
        CompletableFuture.allOf(all.toArray(CompletableFuture[]::new)).get(60, TimeUnit.SECONDS);
        check(await(() -> !world.isChunkLoaded(x >> 4, 200 >> 4) && !world.isChunkLoaded(x >> 4, GOAL >> 4), 40),
            "the way ahead exists but is not loaded");
    }

    /** What happened on the way, seen every tick. */
    private static final class Trip {
        double slowestTick;
        double longestStep;
        double lowest = Double.MAX_VALUE;
        double lastZ;
        int waited;
        boolean inMissingChunk;
    }

    private Trip watch(Craft craft, boolean[] over) throws Exception {
        Trip trip = new Trip();
        trip.lastZ = craft.motion().z;
        sync(() -> {
            Bukkit.getScheduler().runTaskTimer(plugin, task -> look(task, craft, trip, over[0]), 1, 1);
            return null;
        });
        return trip;
    }

    private void look(BukkitTask task, Craft craft, Trip trip, boolean over) {
        if (over) {
            task.cancel();
            return;
        }
        Motion m = craft.motion();
        trip.slowestTick = Math.max(trip.slowestTick, crafts.lastMillis());
        trip.longestStep = Math.max(trip.longestStep, m.z - trip.lastZ);
        trip.lowest = Math.min(trip.lowest, m.y - ground);
        trip.waited += m.obstacle == Motion.Obstacle.LOADING ? 1 : 0;
        trip.lastZ = m.z;
        trip.inMissingChunk |= !world.isChunkLoaded((int) Math.floor(m.x) >> 4, (int) Math.floor(m.z) >> 4);
    }

    private void judge(Craft craft, Trip trip, boolean arrived, double topSpeed) throws Exception {
        check(arrived, "it gets there, having waited " + trip.waited + " ticks for chunks");
        check(onTheSpot == 0, "the server never had to load a chunk on the spot, slowest plugin tick "
            + tenths(trip.slowestTick) + " ms");
        check(trip.longestStep < topSpeed / 20 + 0.1, "it never jumps, longest step " + tenths(trip.longestStep));
        check(!trip.inMissingChunk, "and is never where the world is not");
        check(craft.isActive(), "and is still whole");
    }

    private void fly(int x, boolean exists, boolean struggling) throws Exception {
        loadAround(x, 0, 30);
        if (exists) {
            generateAndUnload(x);
        }
        Craft craft = chopper(x, 20, 0, "Pioneer");
        int before = generated;
        boolean[] over = {false};
        try (AutoCloseable ignored = struggling ? stress() : () -> { }) {
            Trip trip = watch(craft, over);
            // Full throttle, then hands off: the lever has to stay where it was put.
            drive(craft, GO, 45);
            drive(craft, HOLD, 0);
            boolean arrived = await(() -> craft.motion().z > GOAL, 100);
            over[0] = true;
            judge(craft, trip, arrived, 20);
            check(sync(() -> craft.motion().lever > 0.9), "with its throttle where the pilot left it");
        }
        if (!exists) {
            check(generated - before > 20, "over land made on the way");
        }
        sync(() -> {
            craft.motion().lever = 0;
            return null;
        });
        check(await(() -> craft.motion().still(), 30) && dock(craft) == null, "and docks");
    }

    private void drive(int x, boolean struggling) throws Exception {
        loadAround(x, 0, 30);
        Craft car = launched(sync(() -> cart(x, 0, false)), "car", "Settler");
        fuel(car);
        boolean[] over = {false};
        try (AutoCloseable ignored = struggling ? stress() : () -> { }) {
            Trip trip = watch(car, over);
            drive(car, GO, 0);
            boolean arrived = await(() -> car.motion().z > 220, 100);
            over[0] = true;
            judge(car, trip, arrived, 18);
            check(trip.lowest > -0.01, "and never falls through ground that is not there yet");
        }
        drive(car, HOLD, 0);
        check(await(() -> car.motion().still(), 30) && dock(car) == null, "and docks");
    }

    private void train() throws Exception {
        int x = 6400;
        loadAround(x, 0, 30);
        for (int cz = 0; cz <= 340 >> 4; cz++) {
            int fz = cz;
            sync(() -> world.getChunkAtAsync(x >> 4, fz)).get(60, TimeUnit.SECONDS);
            sync(() -> {
                for (int z = Math.max(0, fz << 4); z < (fz << 4) + 16; z++) {
                    at(x + 1, 0, z).setBlockData(Bukkit.createBlockData("rail[shape=north_south]"), false);
                }
                return null;
            });
        }
        Block helm = sync(() -> {
            fill(x, 1, 4, x + 2, 1, 11, Material.IRON_BLOCK);
            at(x + 1, 2, 9).setType(Material.IRON_BLOCK, false);
            return helm(x + 1, 2, 8, "train", "Express");
        });
        check(await(() -> !world.isChunkLoaded(x >> 4, 200 >> 4), 40), "the rails ahead are not loaded");
        Craft train = launched(helm, "train", "Express");
        fuel(train);
        drive(train, GO, 45);
        drive(train, HOLD, 0);
        check(await(() -> train.motion().z > 330, 100), "it does not take them for the end of the track");
        check(await(() -> train.motion().obstacle == Motion.Obstacle.END_OF_TRACK || train.motion().z > 345, 30)
            && sync(() -> train.motion().z < 352), "but stops where they do end, z=" + (int) train.motion().z);
        check(dock(train) == null, "and docks");
    }
}
