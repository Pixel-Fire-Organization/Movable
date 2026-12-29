package dev.pixelfire.movable.selftest;

import dev.pixelfire.movable.core.store.CraftRecord;
import dev.pixelfire.movable.craft.Craft;
import java.util.List;
import org.bukkit.Material;
import org.bukkit.block.Chest;
import org.bukkit.block.Sign;
import org.bukkit.entity.Display;

/** Halting the server with crafts in every state of being saved, and what a restart finds. */
final class Crash extends TestKit {
    Crash(SelfTestPlugin plugin) {
        super(plugin);
    }

    void crash() throws Exception {
        loadAround(0, 60, 100);
        sync(() -> {
            placeCar(0, 0);
            placeCar(20, 0);
            placeCar(40, 0);
            world.save();
            return null;
        });
        // One docked, and the world was saved with only part of it there.
        Craft torn = launched(at(41, 2, 3), "car", "Torn");
        check(dock(torn) == null, "torn car docked");
        sync(() -> {
            for (int x = 40; x <= 42; x++) {
                ((org.bukkit.inventory.BlockInventoryHolder) at(x, 2, 0).getState(false)).getInventory().clear();
                at(x, 2, 0).setType(Material.AIR, false);
            }
            return null;
        });
        // One is in the air with the world saved after it left. One left after the save.
        Craft gone = launched(at(1, 2, 3), "car", "Gone");
        drive(gone, GO, 20);
        sync(() -> {
            world.save();
            return null;
        });
        ticks(100);
        launched(at(21, 2, 3), "car", "Twin");
        ticks(40);
        plugin.getLogger().info("SELFTEST PASSED crash");
        Thread.sleep(500);
        Runtime.getRuntime().halt(0);
    }

    void recover() throws Exception {
        loadAround(0, 60, 100);
        ticks(60);
        List<CraftRecord> records = sync(() -> List.copyOf(movable.store().all()));
        check(records.size() == 3 && records.stream().allMatch(r -> r.state == CraftRecord.State.DOCKED), "all cars are docked again");
        for (int x : new int[] {0, 20, 40}) {
            sync(() -> {
                check(at(x, 2, 0).getState(false) instanceof Chest c && has(c, 3, Material.DIAMOND, 5), "diamonds at " + x);
                check(at(x + 1, 2, 3).getState() instanceof Sign, "helm at " + x);
                return null;
            });
        }
        long red = sync(() -> {
            long n = 0;
            for (int x = -20; x < 80; x++) {
                for (int y = 0; y < 6; y++) {
                    for (int z = -20; z < 80; z++) {
                        n += at(x, y, z).getType() == Material.RED_CONCRETE ? 1 : 0;
                    }
                }
            }
            return n;
        });
        check(red == 72, "no block was doubled or lost: " + red + " of 72");
        check(count(Display.class) == 0, "no drawing left over");
    }
}
