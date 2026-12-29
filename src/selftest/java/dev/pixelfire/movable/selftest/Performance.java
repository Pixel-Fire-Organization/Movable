package dev.pixelfire.movable.selftest;

import dev.pixelfire.movable.core.store.CraftRecord;
import dev.pixelfire.movable.craft.Craft;
import java.nio.file.Files;
import java.nio.file.Path;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.Block;

/** What crafts cost, by size. */
final class Performance extends TestKit {
    Performance(SelfTestPlugin plugin) {
        super(plugin);
    }

    /** The limits are two to three times what a 4-core cloud machine needs, to catch mistakes and not noise. */
    void performance() throws Exception {
        StringBuilder table = new StringBuilder();
        loadAround(0, 150, 220);
        ticks(100);
        table.append("| Craft | Blocks | Drawn | Launch | Worst plugin tick | Plugin, flying straight | Plugin, turning "
            + "| Whole server, idle | Whole server, straight | Whole server, turning |\n|---|---|---|---|---|---|---|---|---|---|\n");
        double idle = both(100)[1];
        int[][] sizes = {{3, 3, 7}, {7, 5, 15}, {15, 13, 41}};
        for (int[] size : sizes) {
            sync(() -> {
                fill(0, 20, 0, size[0] - 1, 20 + size[1] - 1, size[2] - 1, Material.WHITE_WOOL);
                helm(size[0] / 2, 20 + size[1] / 2, -1, "airship", "Bench" + size[0]);
                return null;
            });
            ticks(40);
            double[] worst = {0};
            var watch = sync(() -> Bukkit.getScheduler().runTaskTimer(plugin,
                () -> worst[0] = Math.max(worst[0], crafts.lastMillis()), 1, 1));
            int start = Bukkit.getCurrentTick();
            Craft craft = launched(at(size[0] / 2, 20 + size[1] / 2, -1), "airship", "Bench" + size[0]);
            int launch = Bukkit.getCurrentTick() - start;
            ticks(2);
            sync(() -> {
                watch.cancel();
                craft.record().fuel = 1.0e6;
                return null;
            });
            drive(craft, GO, 40);
            double[] straight = both(100);
            drive(craft, GO_RIGHT, 10);
            double[] turning = both(100);
            table.append(String.format("| %dx%dx%d | %d | %d | %d ticks | %.1f ms | %.3f ms | %.3f ms | %.2f ms | %.2f ms | %.2f ms |%n",
                size[0], size[1], size[2], craft.record().cells.length, craft.visibleBlocks(), launch, worst[0],
                straight[0], turning[0], idle, straight[1], turning[1]));
            String name = craft.record().cells.length + " blocks: ";
            // The first launch after a start also loads code.
            limit(name + "slowest launch tick", worst[0], size == sizes[0] ? 150 : 20);
            limit(name + "plugin, straight", straight[0], 1);
            limit(name + "plugin, turning", turning[0], 2);
            limit(name + "added to the server, straight", straight[1] - idle, 1.5 + craft.visibleBlocks() * 0.003);
            limit(name + "added to the server, turning", turning[1] - idle, 1.5 + craft.visibleBlocks() * 0.004);
            sync(() -> craft.motion().speed = 0);
            check(dock(craft) == null, craft.record().name + " docked");
            sync(() -> {
                CraftRecord.Site s = craft.record().site();
                for (int dx = -45; dx <= 45; dx++) {
                    for (int dz = -45; dz <= 45; dz++) {
                        for (int dy = -8; dy <= 8; dy++) {
                            Block block = world.getBlockAt(s.x() + dx, s.y() + dy, s.z() + dz);
                            if (!block.getType().isAir()) {
                                block.setType(Material.AIR, false);
                            }
                        }
                    }
                }
                return null;
            });
        }
        Files.writeString(Path.of("performance.md"), table);
    }

    private void limit(String what, double millis, double most) {
        check(millis <= most, String.format("%s %.2f ms, limit %.2f ms", what, millis, most));
    }

    /**
     * Milliseconds per tick: this plugin's mean over this many ticks, and the whole server's median over the
     * last 100, which a garbage collection does not disturb.
     */
    private double[] both(int ticks) throws Exception {
        double[] sum = {0};
        var watch = sync(() -> Bukkit.getScheduler().runTaskTimer(plugin, () -> sum[0] += crafts.lastMillis(), 1, 1));
        ticks(ticks);
        return sync(() -> {
            watch.cancel();
            long[] times = Bukkit.getServer().getTickTimes();
            java.util.Arrays.sort(times);
            return new double[] {sum[0] / ticks, times[times.length / 2] / 1.0e6};
        });
    }
}
