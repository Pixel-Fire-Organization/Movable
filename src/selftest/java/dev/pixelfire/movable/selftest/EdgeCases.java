package dev.pixelfire.movable.selftest;

import dev.pixelfire.movable.core.store.CraftRecord;
import dev.pixelfire.movable.craft.Craft;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.WorldType;
import org.bukkit.block.Block;
import org.bukkit.block.Chest;
import org.bukkit.block.Container;
import org.bukkit.block.Lectern;
import org.bukkit.block.ShulkerBox;
import org.bukkit.block.Sign;
import org.bukkit.block.structure.StructureRotation;
import org.bukkit.entity.Item;
import org.bukkit.inventory.ItemStack;

/** What players run into, build and do that a simple drive does not show. */
final class EdgeCases extends TestKit {
    private static final int X = 2000;

    EdgeCases(SelfTestPlugin plugin) {
        super(plugin);
    }

    void run() throws Exception {
        loadAround(X, 60, 190);
        plugin.scenario("into a wall at full speed, at an angle", this::wall);
        plugin.scenario("off a cliff", this::cliff);
        plugin.scenario("up to a deep pond", this::pond);
        plugin.scenario("over slabs, carpet and grass", this::rough);
        plugin.scenario("a house on wheels, turned every way", this::furniture);
        plugin.scenario("launched and docked fifteen times", this::again);
        plugin.scenario("blocks broken while parked", this::broken);
        plugin.scenario("blown up while parked", this::explosion);
        plugin.scenario("a block placed inside a moving craft", this::blockInside);
        plugin.scenario("parked askew against a wall", this::askew);
        plugin.scenario("to the top of the world", this::top);
        plugin.scenario("to the world border", this::border);
        plugin.scenario("into chunks that are not loaded", this::unloaded);
        plugin.scenario("/movable reload under way", this::reload);
        plugin.scenario("world unloaded under way", this::unload);
    }

    private Craft cartAt(int x, int z, String name) throws Exception {
        Craft craft = launched(sync(() -> cart(x, z, false)), "car", name);
        fuel(craft);
        return craft;
    }

    private void wall() throws Exception {
        sync(() -> {
            fill(X - 90, 0, -60, X + 30, 6, -60, Material.BRICKS);
            return null;
        });
        Craft car = cartAt(X, -110, "Rammer");
        drive(car, GO, 10);
        turn(car, 40);
        drive(car, GO, 150);
        double z = sync(() -> car.motion().z);
        check(z > -68 && z < -61 && sync(() -> car.motion().speed == 0), "it stops at the wall, z=" + tenths(z));
        check(sync(() -> blocks(X - 90, 0, -60, X + 30, 6, -60, Material.BRICKS)) == 121 * 7, "the wall is whole");
        drive(car, BACK, 40);
        check(sync(() -> car.motion().z) < z - 3, "it can back out");
        drive(car, HOLD, 80);
        check(dock(car) == null, "and dock");
    }

    private void cliff() throws Exception {
        sync(() -> {
            fill(X + 30, 0, 0, X + 40, 9, 20, Material.STONE);
            return cart(X + 34, 2, false, 10);
        });
        Craft car = launched(at(X + 35, 12, 4), "car", "Faller");
        fuel(car);
        drive(car, GO, 100);
        check(sync(() -> car.motion().y == ground && !car.motion().airborne && car.motion().z > 30), "it lands on its wheels and drives on");
        drive(car, HOLD, 100);
        check(dock(car) == null, "and docks");
    }

    private void pond() throws Exception {
        sync(() -> {
            fill(X + 50, -3, 20, X + 70, -1, 50, Material.WATER);
            return null;
        });
        Craft car = cartAt(X + 59, 0, "Diver");
        drive(car, GO, 120);
        double z = sync(() -> car.motion().z);
        check(z > 15 && z < 22 && sync(() -> car.motion().y == ground), "it stops at the edge, z=" + tenths(z));
        drive(car, BACK, 60);
        check(sync(() -> car.motion().z) < z - 5, "and can turn back");
        drive(car, HOLD, 80);
        check(dock(car) == null, "and docks");
    }

    private void rough() throws Exception {
        sync(() -> {
            int x = X + 80;
            fill(x, 0, 8, x + 6, 0, 10, Material.SHORT_GRASS);
            fill(x, 0, 12, x + 6, 0, 14, Material.RED_CARPET);
            fill(x, 0, 16, x + 6, 0, 24, Material.SMOOTH_STONE_SLAB);
            fill(x, 0, 25, x + 6, 0, 34, Material.SMOOTH_STONE);
            at(x + 3, 0, 38).setType(Material.TORCH, false);
            return null;
        });
        Craft car = cartAt(X + 82, 0, "Bumpy");
        double[] highest = {0};
        var watch = sync(() -> Bukkit.getScheduler().runTaskTimer(plugin,
            () -> highest[0] = Math.max(highest[0], car.motion().y - ground), 1, 1));
        drive(car, GO, 100);
        sync(() -> {
            watch.cancel();
            return null;
        });
        check(sync(() -> car.motion().z > 45 && car.motion().y == ground), "it gets across and back down");
        check(highest[0] >= 1 && highest[0] <= 1.5, "having climbed one block, " + tenths(highest[0]));
        check(sync(() -> at(X + 82, 0, 9).getType() == Material.SHORT_GRASS && at(X + 83, 0, 38).getType() == Material.TORCH
            && at(X + 82, 0, 13).getType() == Material.RED_CARPET), "and flattens nothing");
        drive(car, HOLD, 100);
        check(dock(car) == null, "and docks");
    }

    /** Everything that hangs on, stands on or belongs to another block, and everything that holds things. */
    private void furniture() throws Exception {
        int x = X + 100;
        Block helm = sync(() -> {
            fill(x, 1, 0, x + 6, 1, 8, Material.OAK_PLANKS);
            fill(x, 2, 8, x + 6, 5, 8, Material.OAK_PLANKS);
            at(x, 0, 0).setType(Material.BLACK_WOOL, false);
            Map<int[], String> parts = new LinkedHashMap<>();
            parts.put(new int[] {0, 2, 1}, "oak_door[half=lower,facing=north,hinge=left]");
            parts.put(new int[] {0, 3, 1}, "oak_door[half=upper,facing=north,hinge=left]");
            parts.put(new int[] {2, 2, 2}, "red_bed[part=foot,facing=south]");
            parts.put(new int[] {2, 2, 3}, "red_bed[part=head,facing=south]");
            parts.put(new int[] {1, 3, 7}, "wall_torch[facing=north]");
            parts.put(new int[] {2, 3, 7}, "ladder[facing=north]");
            parts.put(new int[] {4, 3, 7}, "stone_button[face=wall,facing=north]");
            parts.put(new int[] {5, 3, 7}, "lever[face=wall,facing=north]");
            parts.put(new int[] {6, 4, 7}, "blue_wall_banner[facing=north]");
            parts.put(new int[] {4, 2, 4}, "potted_poppy");
            parts.put(new int[] {5, 2, 4}, "white_carpet");
            parts.put(new int[] {6, 2, 4}, "oak_pressure_plate");
            parts.put(new int[] {4, 2, 5}, "lantern");
            parts.put(new int[] {5, 2, 5}, "purple_shulker_box[facing=up]");
            parts.put(new int[] {6, 2, 5}, "lectern[facing=west]");
            parts.put(new int[] {4, 2, 6}, "hopper[facing=down]");
            parts.put(new int[] {6, 2, 6}, "anvil[facing=west]");
            parts.put(new int[] {0, 2, 5}, "oak_stairs[facing=east,shape=straight]");
            parts.put(new int[] {0, 2, 6}, "oak_log[axis=x]");
            parts.forEach((p, data) -> at(x + p[0], p[1], p[2]).setBlockData(Bukkit.createBlockData(data), false));
            ((ShulkerBox) at(x + 5, 2, 5).getState(false)).getInventory().setItem(8, new ItemStack(Material.EMERALD, 12));
            ((Container) at(x + 4, 2, 6).getState(false)).getInventory().setItem(1, new ItemStack(Material.GOLD_INGOT, 3));
            ((Lectern) at(x + 6, 2, 5).getState(false)).getInventory().setItem(0, new ItemStack(Material.WRITABLE_BOOK));
            return helm(x + 3, 3, 7, "truck", "Caravan");
        });
        ticks(5);
        int standing = sync(() -> filled(x - 1, 0, -1, x + 7, 6, 9));
        long items = count(Item.class);
        Block at = helm;
        for (int turn = 1; turn <= 4; turn++) {
            Block from = at;
            Map<Long, String> before = sync(() -> picture(from));
            Craft caravan = launched(from, "truck", "Caravan");
            check(caravan.record().cells.length == standing, "turn " + turn + ": all " + standing + " blocks come along");
            sync(() -> caravan.motion().heading += 90);
            ticks(3);
            check(dock(caravan) == null, "docked");
            CraftRecord.Site site = caravan.record().site();
            at = sync(() -> world.getBlockAt(site.x(), site.y(), site.z()));
            Block to = at;
            // Give anything unsupported time to fall off.
            ticks(20);
            check(sync(() -> picture(to)).equals(turnedRight(before)), "everything is where it was, turned right");
        }
        check(count(Item.class) == items, "nothing fell off");
        Block end = at;
        check(sync(() -> {
            int found = 0;
            for (Block block : nearby(new CraftRecord.Site(world.getUID(), end.getX(), end.getY(), end.getZ(), 0, 0), 9)) {
                if (block.getState(false) instanceof ShulkerBox box && box.getInventory().contains(Material.EMERALD, 12)
                    || block.getState(false) instanceof org.bukkit.block.Hopper hopper && hopper.getInventory().contains(Material.GOLD_INGOT, 3)
                    || block.getState(false) instanceof Lectern lectern && lectern.getInventory().contains(Material.WRITABLE_BOOK)) {
                    found++;
                }
            }
            return found;
        }) == 3, "shulker box, hopper and lectern still hold their things");
    }

    /** Every block around a helm by its place from the helm. */
    private Map<Long, String> picture(Block helm) {
        Map<Long, String> out = new LinkedHashMap<>();
        for (int dx = -9; dx <= 9; dx++) {
            for (int dy = -2; dy <= 3; dy++) {
                for (int dz = -9; dz <= 9; dz++) {
                    Block block = helm.getRelative(dx, dy, dz);
                    if (!block.getType().isAir()) {
                        out.put(dev.pixelfire.movable.core.geom.Cells.pack(dx, dy, dz), block.getBlockData().getAsString());
                    }
                }
            }
        }
        return new java.util.TreeMap<>(out);
    }

    private static Map<Long, String> turnedRight(Map<Long, String> picture) {
        Map<Long, String> out = new java.util.TreeMap<>();
        picture.forEach((cell, data) -> {
            var block = Bukkit.createBlockData(data);
            block.rotate(StructureRotation.CLOCKWISE_90);
            out.put(dev.pixelfire.movable.core.geom.Cells.turn(cell, 1), block.getAsString());
        });
        return out;
    }

    private void again() throws Exception {
        sync(() -> {
            placeCar(X - 40, 0);
            return null;
        });
        Block helm = at(X - 39, 2, 3);
        CraftRecord record = null;
        boolean same = true;
        for (int i = 0; i < 15; i++) {
            Craft car = launched(helm, "car", "Rusty");
            same &= car.record().cells.length == 35 && (record == null || car.record() == record);
            record = car.record();
            drive(car, UP, 2);
            same &= dock(car) == null;
        }
        check(same, "it is the same craft with the same blocks each time");
        check(sync(() -> {
            CraftRecord.Site site = movable.store().byHelm(helm).site();
            return site.x() == helm.getX() && has((Chest) at(X - 40, 2, 0).getState(false), 3, Material.DIAMOND, 5);
        }), "in the same place with the same things in its chest");
        check(count(Item.class) == 0, "and nothing dropped");
    }

    private void broken() throws Exception {
        Craft car = cartAt(X - 60, 0, "Shabby");
        check(dock(car) == null, "docked");
        sync(() -> {
            at(X - 60, 1, 0).setType(Material.AIR, false);
            at(X - 58, 0, 4).setType(Material.AIR, false);
            // Something of someone else's now stands where a wheel was.
            at(X - 60, 0, 0).setType(Material.OBSIDIAN, false);
            return null;
        });
        Craft again = launched(at(X - 59, 2, 2), "car", "Shabby");
        check(again.record().cells.length == CART - 3, "it launches with what is left, " + again.record().cells.length);
        check(sync(() -> at(X - 60, 0, 0).getType()) == Material.OBSIDIAN, "and leaves what is not its own");
        check(dock(again) == null, "and docks");
    }

    private void explosion() throws Exception {
        Craft car = cartAt(X - 70, 0, "Target");
        check(dock(car) == null && car.record().payload != null, "docked, with a second copy kept in case of a crash");
        sync(() -> world.createExplosion(new Location(world, X - 68.5, ground + 2, 0.5), 3, false, true));
        ticks(5);
        check(sync(() -> blocks(X - 72, 0, -2, X - 66, 3, 8, Material.RED_CONCRETE)) < 16, "it is damaged");
        check(sync(() -> at(X - 69, 2, 2).getState() instanceof Sign ? car.record().payload == null
            : movable.store().get(car.record().id) == null), "and a crash would not bring the lost blocks back");
        sync(() -> {
            world.getEntitiesByClass(Item.class).forEach(Item::remove);
            return null;
        });
    }

    private void blockInside() throws Exception {
        Craft car = cartAt(X - 80, 0, "Haunted");
        drive(car, HOLD, 5);
        sync(() -> {
            at(X - 79, 1, 2).setType(Material.OBSIDIAN, false);
            return null;
        });
        drive(car, GO, 60);
        check(sync(() -> car.motion().z) > 15, "it is not stuck, z=" + tenths(sync(() -> car.motion().z)));
        check(sync(() -> at(X - 79, 1, 2).getType()) == Material.OBSIDIAN, "and does not eat the block");
        drive(car, HOLD, 80);
        check(dock(car) == null, "and docks");
    }

    private void askew() throws Exception {
        sync(() -> {
            fill(X - 110, 0, 20, X - 90, 4, 20, Material.BRICKS);
            return null;
        });
        Craft car = cartAt(X - 100, 8, "Askew");
        sync(() -> car.motion().heading = 44);
        ticks(2);
        drive(car, GO, 40);
        drive(car, HOLD, 60);
        check(dock(car) == null, "it finds a place");
        check(sync(() -> blocks(X - 110, 0, 20, X - 90, 4, 20, Material.BRICKS)) == 21 * 5
            && sync(() -> blocks(X - 115, 0, 0, X - 85, 3, 30, Material.RED_CONCRETE)) == 16, "without touching the wall or losing a block");
    }

    private void top() throws Exception {
        int max = world.getMaxHeight() - ground;
        Craft chopper = chopper(X - 130, max - 30, 0, "Icarus");
        drive(chopper, UP, 200);
        double head = sync(() -> chopper.motion().y - ground + 3);
        check(head <= max + 0.5 && head > max - 1, "it stops with its roof at the build limit, " + tenths(head) + " of " + max);
        check(dock(chopper) == null, "and can still dock there");
    }

    private void border() throws Exception {
        sync(() -> {
            world.getWorldBorder().setCenter(X - 140.5, 0);
            world.getWorldBorder().setSize(121);
            return null;
        });
        Craft chopper = chopper(X - 140, 5, 0, "Explorer");
        drive(chopper, GO, 200);
        double nose = sync(() -> chopper.motion().z + 2.5);
        sync(() -> {
            world.getWorldBorder().reset();
            return null;
        });
        check(nose <= 61 && nose > 55, "it stops at the border at z=60, nose at " + tenths(nose));
        check(dock(chopper) == null, "and docks inside");
    }

    private void unloaded() throws Exception {
        Craft chopper = chopper(X - 160, 30, 200, "Pioneer");
        long chunks = sync(() -> (long) world.getLoadedChunks().length);
        drive(chopper, GO, 1200);
        double z = sync(() -> chopper.motion().z);
        check(z > 700, "it gets there, z=" + (int) z);
        check(sync(() -> world.isChunkLoaded((int) chopper.motion().x >> 4, (int) chopper.motion().z >> 4)), "with ground under it");
        drive(chopper, HOLD, 0);
        sync(() -> chopper.motion().lever = 0);
        ticks(150);
        check(dock(chopper) == null, "and docks");
        check(sync(() -> (long) world.getLoadedChunks().length) < chunks + 400, "without keeping the way loaded");
    }

    private void reload() throws Exception {
        Craft car = cartAt(X + 120, 0, "Steady");
        drive(car, GO, 20);
        sync(() -> Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "movable reload"));
        double z = sync(() -> car.motion().z);
        ticks(20);
        check(sync(() -> car.motion().z) > z + 5, "it keeps driving");
        check(sync(() -> Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "movable stats")), "and is counted");
        drive(car, HOLD, 100);
        check(dock(car) == null, "and docks");
    }

    private void unload() throws Exception {
        World other = sync(() -> Bukkit.createWorld(new WorldCreator("other").type(WorldType.FLAT).generateStructures(false)));
        TestKit there = new TestKit(plugin, other) { };
        there.loadAround(0, 0, 40);
        Craft car = there.launched(sync(() -> there.cart(0, 0, false)), "car", "Emigrant");
        there.fuel(car);
        there.drive(car, GO, 20);
        check(sync(() -> Bukkit.unloadWorld(other, true)), "the world unloads");
        check(!car.isActive() && car.record().state == CraftRecord.State.DOCKED && crafts.crafts().isEmpty(), "the car docked first");
        World back = sync(() -> Bukkit.createWorld(new WorldCreator("other").type(WorldType.FLAT)));
        CraftRecord.Site site = car.record().site();
        check(sync(() -> {
            back.getChunkAt(site.x() >> 4, site.z() >> 4);
            return back.getBlockAt(site.x(), site.y(), site.z()).getState() instanceof Sign;
        }), "and is there when the world comes back");
        check(List.of(back.getUID()).contains(site.world()), "in the world it was in");
    }
}
