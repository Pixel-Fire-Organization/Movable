package dev.pixelfire.movable.selftest;

import dev.pixelfire.movable.MovablePlugin;
import dev.pixelfire.movable.config.CraftType;
import dev.pixelfire.movable.core.motion.Controls;
import dev.pixelfire.movable.core.store.CraftRecord;
import dev.pixelfire.movable.craft.Craft;
import dev.pixelfire.movable.craft.CraftManager;
import dev.pixelfire.movable.craft.Refusal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.Chest;
import org.bukkit.block.Container;
import org.bukkit.block.Jukebox;
import org.bukkit.block.Sign;
import org.bukkit.block.data.Directional;
import org.bukkit.block.sign.Side;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Mob;
import org.bukkit.inventory.ItemStack;

/** Building, launching and driving crafts. Tests run on their own thread and borrow the main one. */
abstract class TestKit {
    static final Controls GO = new Controls(true, false, false, false, false, false);
    static final Controls GO_RIGHT = new Controls(true, false, false, true, false, false);
    static final Controls UP = new Controls(false, false, false, false, true, false);
    static final Controls DOWN = new Controls(false, false, false, false, false, true);
    static final Controls HOLD = new Controls(false, false, false, false, false, false);
    static final Controls BACK = new Controls(false, true, false, false, false, false);

    /** Main-thread milliseconds {@link #stress} wastes per tick. A tick has 50. */
    private static final int WASTE = 60;
    /** Blocks in a {@link #cart}, of which 16 are red. */
    static final int CART = 21;

    final SelfTestPlugin plugin;
    final MovablePlugin movable;
    final CraftManager crafts;
    final World world;
    /** Lowest free block above a flat world's four levels. Heights in tests are counted from here. */
    final int ground;

    TestKit(SelfTestPlugin plugin) {
        this(plugin, Bukkit.getWorlds().getFirst());
    }

    TestKit(SelfTestPlugin plugin, World world) {
        this.plugin = plugin;
        this.movable = plugin.movable;
        this.crafts = movable.manager();
        this.world = world;
        this.ground = world.getMinHeight() + 4;
    }

    <T> T sync(Callable<T> work) throws Exception {
        return Bukkit.getScheduler().callSyncMethod(plugin, work).get(60, TimeUnit.SECONDS);
    }

    void ticks(int count) throws Exception {
        CompletableFuture<Void> done = new CompletableFuture<>();
        Bukkit.getScheduler().runTaskLater(plugin, () -> done.complete(null), count);
        done.get(120, TimeUnit.SECONDS);
    }

    void check(boolean ok, String what) {
        plugin.getLogger().info("SELFTEST " + (ok ? "ok   " : "FAIL ") + what);
        if (!ok) {
            plugin.failures++;
        }
    }

    Block at(int x, int y, int z) {
        return world.getBlockAt(x, ground + y, z);
    }

    void fill(int x0, int y0, int z0, int x1, int y1, int z1, Material material) {
        for (int x = x0; x <= x1; x++) {
            for (int y = y0; y <= y1; y++) {
                for (int z = z0; z <= z1; z++) {
                    at(x, y, z).setBlockData(material.createBlockData(), false);
                }
            }
        }
    }

    void removeAnimals() throws Exception {
        sync(() -> {
            world.getEntitiesByClass(Mob.class).forEach(Entity::remove);
            return null;
        });
    }

    void loadAround(int x, int z, int radius) throws Exception {
        List<CompletableFuture<?>> all = new ArrayList<>();
        for (int cx = (x - radius) >> 4; cx <= (x + radius) >> 4; cx++) {
            for (int cz = (z - radius) >> 4; cz <= (z + radius) >> 4; cz++) {
                int fx = cx;
                int fz = cz;
                all.add(sync(() -> {
                    world.addPluginChunkTicket(fx, fz, plugin);
                    return world.getChunkAtAsync(fx, fz);
                }));
            }
        }
        CompletableFuture.allOf(all.toArray(CompletableFuture[]::new)).get(60, TimeUnit.SECONDS);
        ticks(5);
        removeAnimals();
    }

    /** A helm sign on the north side of a block, so forward is south (+Z). */
    Block helm(int x, int y, int z, String type, String name) {
        Block block = at(x, y, z);
        Directional data = (Directional) Material.OAK_WALL_SIGN.createBlockData();
        data.setFacing(BlockFace.NORTH);
        block.setBlockData(data, false);
        Sign sign = (Sign) block.getState();
        sign.getSide(Side.FRONT).line(0, Component.text("[Movable]"));
        sign.getSide(Side.FRONT).line(1, Component.text(type));
        sign.getSide(Side.FRONT).line(2, Component.text(name));
        sign.update(true, false);
        return block;
    }

    Object launch(Block helm, String type, String name) throws Exception {
        CompletableFuture<Object> result = new CompletableFuture<>();
        sync(() -> {
            CraftType craftType = crafts.types().get(type);
            crafts.launch(helm, craftType, name, null, outcome -> {
                if (outcome instanceof Craft craft) {
                    // Or it would dock itself while the test is still looking.
                    craft.remoteControls(HOLD);
                }
                result.complete(outcome);
            });
            return null;
        });
        return result.get(60, TimeUnit.SECONDS);
    }

    Craft launched(Block helm, String type, String name) throws Exception {
        Object result = launch(helm, type, name);
        if (result instanceof Refusal refusal) {
            throw new IllegalStateException(name + " refused: " + refusal.key() + " " + List.of(refusal.values()));
        }
        return (Craft) result;
    }

    Refusal dock(Craft craft) throws Exception {
        CompletableFuture<Refusal> result = new CompletableFuture<>();
        sync(() -> {
            crafts.dock(craft, null, result::complete);
            return null;
        });
        return result.get(60, TimeUnit.SECONDS);
    }

    /** Null controls hand the craft back to its automatic docking. */
    void drive(Craft craft, Controls controls, int ticks) throws Exception {
        sync(() -> {
            craft.remoteControls(controls);
            return null;
        });
        ticks(ticks);
    }

    /** Turns right to at least this heading. Decided on the main thread, which may be running ahead of the test. */
    void turn(Craft craft, float heading) throws Exception {
        CompletableFuture<Void> done = new CompletableFuture<>();
        sync(() -> {
            craft.remoteControls(GO_RIGHT);
            Bukkit.getScheduler().runTaskTimer(plugin, task -> {
                if (craft.motion().heading >= heading) {
                    craft.remoteControls(HOLD);
                    task.cancel();
                    done.complete(null);
                }
            }, 1, 1);
            return null;
        });
        done.get(60, TimeUnit.SECONDS);
    }

    long count(Class<? extends Entity> type) throws Exception {
        return sync(() -> (long) world.getEntitiesByClass(type).size());
    }

    void placeCar(int x, int z) {
        fill(x, 1, z, x + 2, 1, z + 5, Material.RED_CONCRETE);
        for (int dx = 0; dx <= 2; dx += 2) {
            at(x + dx, 0, z).setType(Material.BLACK_WOOL, false);
            at(x + dx, 0, z + 5).setType(Material.BLACK_WOOL, false);
        }
        fill(x, 2, z + 4, x + 2, 2, z + 5, Material.RED_CONCRETE);
        at(x + 1, 2, z + 2).setType(Material.OAK_STAIRS, false);
        at(x, 2, z).setBlockData(Bukkit.createBlockData("chest[facing=north,type=left]"), false);
        at(x + 1, 2, z).setBlockData(Bukkit.createBlockData("chest[facing=north,type=right]"), false);
        at(x + 2, 2, z).setType(Material.JUKEBOX, false);
        at(x + 2, 2, z + 1).setType(Material.FURNACE, false);
        at(x, 2, z + 1).setType(Material.OAK_FENCE_GATE, false);
        ((Chest) at(x, 2, z).getState(false)).getBlockInventory().setItem(3, new ItemStack(Material.DIAMOND, 5));
        ((Chest) at(x + 1, 2, z).getState(false)).getBlockInventory().setItem(26, new ItemStack(Material.COAL, 7));
        Jukebox jukebox = (Jukebox) at(x + 2, 2, z).getState();
        jukebox.setRecord(new ItemStack(Material.MUSIC_DISC_CAT));
        jukebox.update(true, false);
        ((Container) at(x + 2, 2, z + 1).getState(false)).getInventory().setItem(0, new ItemStack(Material.RAW_IRON, 9));
        helm(x + 1, 2, z + 3, "car", "Rusty");
    }

    static boolean has(Chest chest, int slot, Material material, int amount) {
        ItemStack item = chest.getBlockInventory().getItem(slot);
        return item != null && item.getType() == material && item.getAmount() == amount;
    }

    List<Block> nearby(CraftRecord.Site site, int radius) {
        List<Block> out = new ArrayList<>();
        for (int x = -radius; x <= radius; x++) {
            for (int y = -radius; y <= radius; y++) {
                for (int z = -radius; z <= radius; z++) {
                    out.add(world.getBlockAt(site.x() + x, site.y() + y, site.z() + z));
                }
            }
        }
        return out;
    }

    /** A small car, three wide and five long, facing south or north. Returns its helm. */
    Block cart(int x, int z, boolean north) {
        return cart(x, z, north, 0);
    }

    Block cart(int x, int z, boolean north, int y) {
        fill(x, y + 1, z, x + 2, y + 1, z + 4, Material.RED_CONCRETE);
        for (int dx = 0; dx <= 2; dx += 2) {
            at(x + dx, y, z).setType(Material.BLACK_WOOL, false);
            at(x + dx, y, z + 4).setType(Material.BLACK_WOOL, false);
        }
        at(x + 1, y + 2, z + (north ? 1 : 3)).setType(Material.RED_CONCRETE, false);
        Block helm = helm(x + 1, y + 2, z + 2, "car", "Cart");
        if (north) {
            Directional data = (Directional) helm.getBlockData();
            data.setFacing(BlockFace.SOUTH);
            helm.setBlockData(data, false);
        }
        return helm;
    }

    void fuel(Craft craft) throws Exception {
        sync(() -> craft.record().fuel = 1.0e6);
    }

    /** How many blocks of a material are in this box. */
    int blocks(int x0, int y0, int z0, int x1, int y1, int z1, Material material) {
        int count = 0;
        for (int x = x0; x <= x1; x++) {
            for (int y = y0; y <= y1; y++) {
                for (int z = z0; z <= z1; z++) {
                    count += at(x, y, z).getType() == material ? 1 : 0;
                }
            }
        }
        return count;
    }

    /** How many blocks of any kind are in this box. */
    int filled(int x0, int y0, int z0, int x1, int y1, int z1) {
        return (x1 - x0 + 1) * (y1 - y0 + 1) * (z1 - z0 + 1) - blocks(x0, y0, z0, x1, y1, z1, Material.AIR);
    }

    /** A small helicopter facing south, fuelled and in the air. */
    Craft chopper(int x, int y, int z, String name) throws Exception {
        Block helm = sync(() -> {
            fill(x, y, z, x + 2, y + 1, z + 4, Material.WHITE_WOOL);
            at(x + 1, y + 2, z + 3).setType(Material.WHITE_WOOL, false);
            return helm(x + 1, y + 2, z + 2, "helicopter", name);
        });
        Craft craft = launched(helm, "helicopter", name);
        fuel(craft);
        return craft;
    }

    /** Fills every tick with useless work, and has the server generate land elsewhere all the while. */
    AutoCloseable stress() throws Exception {
        var waste = sync(() -> Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            long end = System.nanoTime() + WASTE * 1_000_000L;
            while (System.nanoTime() < end) {
                Thread.onSpinWait();
            }
        }, 1, 1));
        int far = 20_000 + Bukkit.getCurrentTick() * 32;
        sync(() -> {
            for (int i = 0; i < 400; i++) {
                world.getChunkAtAsync((far >> 4) + i % 20, 2000 + i / 20);
            }
            return null;
        });
        return () -> sync(() -> {
            waste.cancel();
            return null;
        });
    }

    /** Waits until something is so, looking every other tick. Returns whether it came to be. */
    boolean await(Callable<Boolean> what, int seconds) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds);
        while (System.nanoTime() < end) {
            if (sync(what)) {
                return true;
            }
            ticks(2);
        }
        return false;
    }

    static String tenths(double value) {
        return String.format(java.util.Locale.ROOT, "%.1f", value);
    }
}
