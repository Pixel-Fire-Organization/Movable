package dev.pixelfire.movable.selftest;

import dev.pixelfire.movable.MovablePlugin;
import dev.pixelfire.movable.config.CraftType;
import dev.pixelfire.movable.core.motion.Controls;
import dev.pixelfire.movable.core.store.CraftRecord;
import dev.pixelfire.movable.craft.Craft;
import dev.pixelfire.movable.craft.CraftManager;
import dev.pixelfire.movable.craft.Refusal;
import dev.pixelfire.movable.event.CraftDockEvent;
import dev.pixelfire.movable.event.CraftLaunchEvent;
import dev.pixelfire.movable.event.ProtectionProbeEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.Chest;
import org.bukkit.block.Container;
import org.bukkit.block.Jukebox;
import org.bukkit.block.Sign;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Directional;
import org.bukkit.block.sign.Side;
import org.bukkit.entity.Cow;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Item;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.SpawnCategory;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Drives real crafts on a real server and stops it with the result. The system property
 * {@code movable.selftest} picks what to run: {@code integration}, {@code e2e} (needs tools/testbot),
 * {@code performance}, {@code crash} (halts the server with a craft in the air) or {@code recover} (run
 * after {@code crash}). tools/test.sh runs them and judges the log.
 */
public final class SelfTestPlugin extends JavaPlugin implements Listener {
    private static final Controls GO = new Controls(true, false, false, false, false, false);
    private static final Controls GO_RIGHT = new Controls(true, false, false, true, false, false);
    private static final Controls UP = new Controls(false, false, false, false, true, false);
    private static final Controls DOWN = new Controls(false, false, false, false, false, true);
    private static final Controls HOLD = new Controls(false, false, false, false, false, false);
    private static final Controls BACK = new Controls(false, true, false, false, false, false);

    private MovablePlugin movable;
    private CraftManager crafts;
    private World world;
    private int ground;
    private int failures;
    private boolean veto;
    private boolean fenced;
    private int probes;
    private volatile CompletableFuture<long[]> report;

    @Override
    public void onEnable() {
        String mode = System.getProperty("movable.selftest", "");
        if (mode.isEmpty()) {
            return;
        }
        getLogger().info("SELFTEST starting " + mode);
        movable = getPlugin(MovablePlugin.class);
        crafts = movable.manager();
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getScheduler().runTaskLater(this, () -> Thread.ofPlatform().name("selftest").start(() -> run(mode)), 40);
    }

    @EventHandler
    public void onLaunch(CraftLaunchEvent event) {
        event.setCancelled(veto);
    }

    @EventHandler
    public void onDock(CraftDockEvent event) {
        event.setCancelled(veto);
    }

    @EventHandler
    public void onProbe(ProtectionProbeEvent event) {
        probes++;
        event.setCancelled(fenced);
    }

    /** The bot answers {@code BOT report} with this command: camera resets seen, bytes received. */
    @EventHandler
    public void onCommand(PlayerCommandPreprocessEvent event) {
        String[] parts = event.getMessage().split(" ");
        if (parts[0].equals("/botreport")) {
            event.setCancelled(true);
            report.complete(new long[] {Long.parseLong(parts[1]), Long.parseLong(parts[2])});
        }
    }

    private void run(String mode) {
        try {
            world = sync(() -> {
                World w = Bukkit.getWorlds().getFirst();
                // A flat world is four levels of blocks.
                ground = w.getMinHeight() + 4;
                // Animals would cost time and traffic of their own.
                for (SpawnCategory category : SpawnCategory.values()) {
                    if (category != SpawnCategory.MISC) {
                        w.setSpawnLimit(category, 0);
                    }
                }
                return w;
            });
            if (!mode.equals("performance") && !mode.equals("e2e")) {
                // No need to wait for real time when nothing is being measured.
                sync(() -> Bukkit.getServerTickManager().requestGameToSprint(1_000_000));
            }
            switch (mode) {
                case "integration" -> {
                    scenario("land", this::car);
                    scenario("water", this::boat);
                    scenario("under water", this::submarine);
                    scenario("rails", this::train);
                    scenario("refusals and helicopter", this::refusals);
                    scenario("no room to dock", this::rebuildAndStow);
                    scenario("plane", this::plane);
                }
                case "crash" -> crash();
                case "recover" -> recover();
                case "e2e" -> player();
                case "performance" -> performance();
                default -> throw new IllegalArgumentException(mode);
            }
        } catch (Throwable e) {
            broken(mode, e);
        }
        getLogger().info("SELFTEST " + (failures == 0 ? "PASSED " : "FAILED ") + mode);
        Bukkit.getScheduler().runTask(this, Bukkit::shutdown);
    }

    @FunctionalInterface
    private interface Scenario {
        void run() throws Exception;
    }

    /** One that breaks is reported and does not stop the ones after it. */
    private void scenario(String name, Scenario scenario) {
        getLogger().info("SELFTEST == " + name);
        try {
            scenario.run();
        } catch (Exception e) {
            broken(name, e);
        }
    }

    private void broken(String what, Throwable e) {
        failures++;
        getLogger().log(java.util.logging.Level.SEVERE, "SELFTEST error " + what + ": " + e, e);
    }

    // Helpers. The test runs on its own thread and borrows the main one.

    private <T> T sync(Callable<T> work) throws Exception {
        return Bukkit.getScheduler().callSyncMethod(this, work).get(60, TimeUnit.SECONDS);
    }

    private void ticks(int count) throws Exception {
        CompletableFuture<Void> done = new CompletableFuture<>();
        Bukkit.getScheduler().runTaskLater(this, () -> done.complete(null), count);
        done.get(120, TimeUnit.SECONDS);
    }

    private void check(boolean ok, String what) {
        getLogger().info("SELFTEST " + (ok ? "ok   " : "FAIL ") + what);
        if (!ok) {
            failures++;
        }
    }

    private Block at(int x, int y, int z) {
        return world.getBlockAt(x, ground + y, z);
    }

    private void fill(int x0, int y0, int z0, int x1, int y1, int z1, Material material) {
        for (int x = x0; x <= x1; x++) {
            for (int y = y0; y <= y1; y++) {
                for (int z = z0; z <= z1; z++) {
                    at(x, y, z).setBlockData(material.createBlockData(), false);
                }
            }
        }
    }

    private void removeAnimals() throws Exception {
        sync(() -> {
            world.getEntitiesByClass(Mob.class).forEach(Entity::remove);
            return null;
        });
    }

    private void loadAround(int x, int z, int radius) throws Exception {
        List<CompletableFuture<?>> all = new ArrayList<>();
        for (int cx = (x - radius) >> 4; cx <= (x + radius) >> 4; cx++) {
            for (int cz = (z - radius) >> 4; cz <= (z + radius) >> 4; cz++) {
                int fx = cx;
                int fz = cz;
                all.add(sync(() -> {
                    world.addPluginChunkTicket(fx, fz, this);
                    return world.getChunkAtAsync(fx, fz);
                }));
            }
        }
        CompletableFuture.allOf(all.toArray(CompletableFuture[]::new)).get(60, TimeUnit.SECONDS);
        ticks(5);
        removeAnimals();
    }

    /** A helm sign on the north side of a block, so forward is south (+Z). */
    private Block helm(int x, int y, int z, String type, String name) {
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

    private Object launch(Block helm, String type, String name) throws Exception {
        CompletableFuture<Object> result = new CompletableFuture<>();
        sync(() -> {
            CraftType craftType = crafts.types().get(type);
            crafts.launch(helm, craftType, name, null, result::complete);
            return null;
        });
        return result.get(60, TimeUnit.SECONDS);
    }

    private Craft launched(Block helm, String type, String name) throws Exception {
        Object result = launch(helm, type, name);
        if (result instanceof Refusal refusal) {
            throw new IllegalStateException(name + " refused: " + refusal.key() + " " + List.of(refusal.values()));
        }
        return (Craft) result;
    }

    private Refusal dock(Craft craft) throws Exception {
        CompletableFuture<Refusal> result = new CompletableFuture<>();
        sync(() -> {
            crafts.dock(craft, null, result::complete);
            return null;
        });
        return result.get(60, TimeUnit.SECONDS);
    }

    /** Null controls hand the craft back to its automatic docking. */
    private void drive(Craft craft, Controls controls, int ticks) throws Exception {
        sync(() -> {
            craft.remoteControls(controls);
            return null;
        });
        ticks(ticks);
    }

    /** Turns right to at least this heading. Decided on the main thread, which may be running ahead of the test. */
    private void turn(Craft craft, float heading) throws Exception {
        CompletableFuture<Void> done = new CompletableFuture<>();
        sync(() -> {
            craft.remoteControls(GO_RIGHT);
            Bukkit.getScheduler().runTaskTimer(this, task -> {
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

    private long count(Class<? extends Entity> type) throws Exception {
        return sync(() -> (long) world.getEntitiesByClass(type).size());
    }

    private void placeCar(int x, int z) {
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

    private void car() throws Exception {
        loadAround(0, 60, 140);
        sync(() -> {
            // A road the car must not pick up, and a kerb to climb.
            fill(-12, -1, -10, 12, -1, 200, Material.GRAY_CONCRETE);
            fill(-12, 0, 40, 12, 0, 200, Material.GRAY_CONCRETE);
            placeCar(0, 0);
            world.spawn(new Location(world, 1.5, ground + 3, 4.8), Cow.class, cow -> cow.setAI(false));
            return null;
        });
        ticks(5);
        // Two launches of the same blocks at once must not make two cars.
        CompletableFuture<Object> rival = new CompletableFuture<>();
        sync(() -> {
            crafts.launch(at(1, 2, 3), crafts.types().get("truck"), "Rusty", null, rival::complete);
            return null;
        });
        Object mine = launch(at(1, 2, 3), "car", "Rusty");
        Object other = rival.get(60, TimeUnit.SECONDS);
        check(mine instanceof Craft ^ other instanceof Craft, "only one of two launches wins");
        Craft first = (Craft) (mine instanceof Craft ? mine : other);
        check(dock(first) == null, "and docks");
        Craft car = launched(at(1, 2, 3), "car", "Rusty");
        check(car.record().cells.length == 18 + 4 + 6 + 7, "car is " + car.record().cells.length + " blocks, without the road");
        check(sync(() -> at(0, 2, 0).getType().isAir() && at(1, 1, 3).getType().isAir()), "car left the world");
        check(sync(() -> at(0, -1, 0).getType() == Material.GRAY_CONCRETE), "road stayed");
        check(count(Item.class) == 0, "nothing was dropped");
        check(count(Interaction.class) == 1 && count(Display.class) >= car.visibleBlocks(), "car is drawn");
        check(car.aboard().size() == 1, "the cow came along");

        drive(car, GO, 100);
        double[] pose = sync(() -> new double[] {car.motion().x, car.motion().y, car.motion().z, car.motion().speed * 20});
        check(pose[2] > 45 && Math.abs(pose[0] - 1.5) < 0.01, "car drove to z=" + (int) pose[2]);
        check(Math.abs(pose[1] - ground - 1) < 0.01, "car climbed the kerb");
        check(Math.abs(pose[3] - 18) < 0.1, "car is at top speed, " + pose[3]);
        check(sync(() -> {
            Entity cow = car.aboard().getFirst();
            return Math.abs(cow.getLocation().getZ() - car.motion().z) < 4;
        }), "the cow kept up");
        double fuel = sync(() -> car.record().fuel);
        check(fuel > 70 && fuel < 80, "burned coal from the chest, " + (int) fuel + " s left");
        turn(car, 85);
        drive(car, Controls.NONE, 100);
        float heading = sync(() -> car.motion().heading);
        check(heading > 45 && heading < 135, "car turned to " + (int) heading);
        check(sync(() -> car.motion().still()), "car stopped");

        check(dock(car) == null, "car docked");
        CraftRecord record = car.record();
        CraftRecord.Site site = record.site();
        check(site.quarters() == 1, "turned a quarter");
        check(record.state == CraftRecord.State.DOCKED && movable.store().byHelm(
            world.getBlockAt(site.x(), site.y(), site.z())) == record, "helm is known at its new place");
        check(count(Interaction.class) == 0 && count(Display.class) == 0, "drawing is gone");
        sync(() -> {
            // Cell (dx, dz) from the helm is now at (-dz, dx).
            Block left = world.getBlockAt(site.x() + 3, site.y(), site.z() - 1);
            Block right = world.getBlockAt(site.x() + 3, site.y(), site.z());
            check(left.getState(false) instanceof Chest c && has(c, 3, Material.DIAMOND, 5), "diamonds are in the left chest");
            check(right.getState(false) instanceof Chest c && has(c, 26, Material.COAL, 6), "one coal was used from the right chest");
            BlockData data = left.getBlockData();
            check(data.getAsString().contains("facing=east") && data.getAsString().contains("type=left"), "chest turned: " + data.getAsString());
            check(((Chest) left.getState(false)).getInventory().getSize() == 54, "chests are still a pair");
            Block jukebox = world.getBlockAt(site.x() + 3, site.y(), site.z() + 1);
            check(jukebox.getState() instanceof Jukebox j && j.getRecord().getType() == Material.MUSIC_DISC_CAT, "record is in the jukebox");
            Block furnace = world.getBlockAt(site.x() + 2, site.y(), site.z() + 1);
            check(furnace.getState(false) instanceof Container c && c.getInventory().getItem(0) != null
                && c.getInventory().getItem(0).getAmount() == 9, "iron is in the furnace");
            Sign sign = (Sign) world.getBlockAt(site.x(), site.y(), site.z()).getState();
            check(PlainTextComponentSerializer.plainText().serialize(sign.getSide(Side.FRONT).line(2)).equals("Rusty"), "sign kept its text");
            check(world.getEntitiesByClass(Cow.class).stream().noneMatch(Entity::isInsideVehicle), "the cow got off");
            return null;
        });
        check(count(Item.class) == 0, "still nothing dropped");

        // A pier built against the parked car must not become part of it.
        sync(() -> {
            for (int i = 1; i < 6; i++) {
                world.getBlockAt(site.x() + 3, site.y() - 1, site.z() + 1 + i).setType(Material.OAK_PLANKS, false);
            }
            return null;
        });
        int before = record.cells.length;
        Craft again = launched(sync(() -> world.getBlockAt(site.x(), site.y(), site.z())), "car", "Rusty");
        check(again.record() == record && again.record().cells.length == before, "relaunch remembers its blocks");
        check(dock(again) == null && record.site().equals(new CraftRecord.Site(
            site.world(), site.x(), site.y(), site.z(), 0, record.site().time())), "docked where it stood");
    }

    private static boolean has(Chest chest, int slot, Material material, int amount) {
        ItemStack item = chest.getBlockInventory().getItem(slot);
        return item != null && item.getType() == material && item.getAmount() == amount;
    }

    private void boat() throws Exception {
        loadAround(200, 40, 80);
        sync(() -> {
            fill(180, -1, -10, 220, -1, 90, Material.STONE);
            fill(180, 0, -10, 220, 4, 90, Material.STONE);
            fill(181, 0, -9, 219, 4, 89, Material.WATER);
            // Hull three deep, floor on the bottom, open top.
            fill(198, 3, 0, 202, 6, 8, Material.OAK_PLANKS);
            fill(199, 4, 1, 201, 6, 7, Material.AIR);
            at(200, 4, 4).setType(Material.OAK_STAIRS, false);
            at(200, 5, 6).setType(Material.OAK_PLANKS, false);
            at(200, 4, 6).setType(Material.OAK_PLANKS, false);
            helm(200, 5, 5, "boat", "Dinghy");
            return null;
        });
        Craft boat = launched(at(200, 5, 5), "boat", "Dinghy");
        check(sync(() -> at(200, 4, 2).getType() == Material.WATER && at(198, 4, 4).getType() == Material.WATER
            && at(198, 5, 4).getType().isAir()), "the sea closed behind the boat");
        drive(boat, GO, 60);
        check(sync(() -> boat.motion().z > 15 && Math.abs(boat.motion().y - ground - 3) < 0.05), "boat sailed level");
        drive(boat, Controls.NONE, 120);
        check(dock(boat) == null, "boat docked");
        CraftRecord.Site site = boat.record().site();
        check(sync(() -> {
            Block inside = world.getBlockAt(site.x(), site.y() - 1, site.z() - 2);
            Block hull = world.getBlockAt(site.x() + 2, site.y() - 1, site.z());
            Block outside = world.getBlockAt(site.x() + 3, site.y() - 1, site.z());
            return inside.getType().isAir() && hull.getType() == Material.OAK_PLANKS && outside.getType() == Material.WATER;
        }), "boat is dry inside");
        ticks(40);
        check(sync(() -> world.getBlockAt(site.x(), site.y() - 1, site.z() - 2).getType().isAir()), "and stays dry");
    }

    private void submarine() throws Exception {
        loadAround(300, 30, 80);
        sync(() -> {
            fill(285, 0, -5, 315, 12, 75, Material.STONE);
            fill(286, 1, -4, 314, 12, 74, Material.WATER);
            fill(298, 9, 0, 302, 12, 8, Material.IRON_BLOCK);
            fill(299, 10, 1, 301, 11, 7, Material.AIR);
            at(299, 10, 7).setType(Material.CHEST, false);
            ((Chest) at(299, 10, 7).getState(false)).getBlockInventory().addItem(new ItemStack(Material.COAL_BLOCK, 4));
            helm(300, 10, 6, "submarine", "Nemo");
            return null;
        });
        Craft sub = launched(at(300, 10, 6), "submarine", "Nemo");
        drive(sub, DOWN, 30);
        check(sync(() -> sub.motion().y < ground + 6), "submarine dived to " + (int) (sub.motion().y - ground));
        drive(sub, GO, 60);
        check(sync(() -> sub.motion().z > 10), "and went forward under water");
        drive(sub, UP, 100);
        check(sync(() -> Math.abs(sub.motion().y - ground - 9) < 0.05), "it surfaces no higher than it was built");
        drive(sub, BACK, 80);
        drive(sub, HOLD, 60);
        sync(() -> sub.motion().speed = 0);
        check(dock(sub) == null, "submarine docked");
        CraftRecord.Site site = sub.record().site();
        check(sync(() -> world.getBlockAt(site.x(), site.y(), site.z() - 3).getType().isAir()
            && world.getBlockAt(site.x() + 3, site.y(), site.z()).getType() == Material.WATER), "dry inside, wet outside");
    }

    private void plane() throws Exception {
        loadAround(-300, 200, 260);
        sync(() -> {
            fill(-300, 1, 0, -300, 2, 8, Material.WHITE_CONCRETE);
            fill(-305, 1, 4, -295, 1, 5, Material.WHITE_CONCRETE);
            for (int[] wheel : new int[][] {{-302, 4}, {-298, 4}, {-300, 0}}) {
                at(wheel[0], 0, wheel[1]).setType(Material.BLACK_WOOL, false);
            }
            helm(-300, 3, 5, "plane", "Swift");
            at(-300, 3, 6).setType(Material.WHITE_CONCRETE, false);
            return null;
        });
        Craft plane = launched(at(-300, 3, 5), "plane", "Swift");
        sync(() -> plane.record().fuel = 1000);
        check(plane.record().cells.length == 18 + 20 + 3 + 2, "plane kept its wings and wheels, " + plane.record().cells.length);
        drive(plane, UP, 20);
        check(sync(() -> plane.motion().y == ground), "it cannot take off standing still");
        drive(plane, GO, 80);
        check(sync(() -> !plane.motion().airborne && plane.motion().z > 20), "it rolls down the runway");
        drive(plane, UP, 60);
        double height = sync(() -> plane.motion().y - ground);
        check(height > 15 && sync(() -> plane.motion().airborne && plane.motion().pitch < -20), "it took off, height " + (int) height);
        drive(plane, BACK, 40);
        drive(plane, HOLD, 400);
        check(sync(() -> !plane.motion().airborne && plane.motion().y == ground && plane.motion().still()), "it came down and stopped");
        check(dock(plane) == null, "plane docked");
    }

    private void train() throws Exception {
        loadAround(400, 40, 90);
        sync(() -> {
            for (int z = 0; z < 40; z++) {
                at(400, 0, z).setBlockData(Bukkit.createBlockData("rail[shape=north_south]"), false);
            }
            at(400, 0, 40).setBlockData(Bukkit.createBlockData("rail[shape=north_east]"), false);
            for (int x = 401; x < 440; x++) {
                at(x, 0, 40).setBlockData(Bukkit.createBlockData("rail[shape=east_west]"), false);
            }
            fill(399, 1, 4, 401, 2, 11, Material.IRON_BLOCK);
            at(400, 3, 8).setType(Material.IRON_BLOCK, false);
            at(399, 3, 4).setType(Material.BARREL, false);
            ((Container) at(399, 3, 4).getState(false)).getInventory().addItem(new ItemStack(Material.COAL_BLOCK, 2));
            helm(400, 3, 7, "train", "Express");
            return null;
        });
        Craft train = launched(at(400, 3, 7), "train", "Express");
        drive(train, GO, 160);
        double[] pose = sync(() -> new double[] {train.motion().x, train.motion().z, train.motion().heading});
        check(pose[0] > 425 && Math.abs(pose[1] - 40.5) < 0.01 && Math.abs(pose[2] + 90) < 0.01,
            "train took the curve and stopped at the end of the track, x=" + (int) pose[0]);
        check(dock(train) == null, "train docked");
        check(sync(() -> at(430, 0, 40).getType() == Material.RAIL), "rails are untouched");
    }

    private void refusals() throws Exception {
        loadAround(0, -100, 40);
        sync(() -> {
            fill(-3, 0, -103, 3, 3, -97, Material.OAK_PLANKS);
            helm(0, 2, -104, "airship", "Brick");
            return null;
        });
        check(launch(at(0, 2, -104), "airship", "Brick") instanceof Refusal r && r.key().equals("missing-blocks"), "an airship needs wool");
        check(launch(at(0, 2, -104), "boat", "Brick") instanceof Refusal r && r.key().equals("no-water"), "a boat needs water");
        check(launch(at(0, 2, -104), "train", "Brick") instanceof Refusal r && r.key().equals("no-rail"), "a train needs rails");
        veto = true;
        check(launch(at(0, 2, -104), "helicopter", "Brick") instanceof Refusal r && r.key().equals("refused"), "other plugins can refuse");
        veto = false;
        check(count(Display.class) == 0 && sync(() -> at(0, 0, -100).getType() == Material.OAK_PLANKS), "refusing changes nothing");

        Craft heli = launched(at(0, 2, -104), "helicopter", "Brick");
        check(sync(() -> heli.motion().y == ground), "helicopter needs no wool");
        drive(heli, UP, 5);
        check(sync(() -> heli.motion().y == ground), "no fuel, no lift");
        sync(() -> {
            heli.record().fuel = 1000;
            return null;
        });
        drive(heli, UP, 60);
        drive(heli, Controls.NONE, 30);
        check(sync(() -> heli.motion().y > ground + 10), "helicopter rose");
        veto = true;
        check(dock(heli) != null && heli.isActive(), "a refused dock leaves the craft in the air");
        veto = false;
        sync(() -> {
            world.getEntitiesByClass(Display.class).forEach(Entity::remove);
            return null;
        });
        ticks(3);
        check(count(Display.class) >= heli.visibleBlocks(), "killed displays are drawn again");
        check(dock(heli) == null, "helicopter docked in the air");
    }

    private void rebuildAndStow() throws Exception {
        CompletableFuture<Refusal> done = new CompletableFuture<>();
        CraftRecord record = sync(() -> movable.store().all().stream()
            .filter(r -> r.name.equals("Brick")).findFirst().orElseThrow());
        Craft heli = launched(sync(() -> {
            CraftRecord.Site s = record.site();
            return world.getBlockAt(s.x(), s.y(), s.z());
        }), "helicopter", "Brick");
        sync(() -> {
            // Box it in: nowhere to dock, so it must be stowed instead of lost.
            int x = (int) heli.motion().x;
            int y = (int) heli.motion().y - ground;
            int z = (int) heli.motion().z;
            for (int dx = -12; dx <= 12; dx++) {
                for (int dy = -8; dy <= 10; dy++) {
                    for (int dz = -12; dz <= 12; dz++) {
                        Block block = at(x + dx, y + dy, z + dz);
                        if (Math.floorMod(dx + dy + dz, 3) == 0 && block.getType().isAir()) {
                            block.setType(Material.GLASS, false);
                        }
                    }
                }
            }
            return null;
        });
        drive(heli, null, 1);
        check(dock(heli) instanceof Refusal r && r.key().equals("no-room"), "no room to dock among blocks");
        ticks(200);
        check(record.state == CraftRecord.State.STOWED && count(Display.class) == 0, "it was stowed");
        sync(() -> {
            CraftRecord.Site s = record.site();
            for (int dx = -14; dx <= 14; dx++) {
                for (int dy = -12; dy <= 12; dy++) {
                    for (int dz = -14; dz <= 14; dz++) {
                        Block block = world.getBlockAt(s.x() + dx, s.y() + dy, s.z() + dz);
                        if (block.getType() == Material.GLASS) {
                            block.setType(Material.AIR, false);
                        }
                    }
                }
            }
            movable.recovery().recall(record, null, done::complete);
            return null;
        });
        check(done.get(30, TimeUnit.SECONDS) == null && record.state == CraftRecord.State.DOCKED, "and recalled");
        check(sync(() -> {
            CraftRecord.Site s = record.site();
            return world.getBlockAt(s.x(), s.y(), s.z()).getState() instanceof Sign;
        }), "with its helm");
    }

    // A real client.

    private void bot(Player player, String order) throws Exception {
        sync(() -> {
            player.sendMessage(Component.text("BOT " + order));
            return null;
        });
    }

    private long[] botReport(Player player, String label) throws Exception {
        report = new CompletableFuture<>();
        bot(player, "report " + label);
        return report.get(10, TimeUnit.SECONDS);
    }

    /** Has the bot look at a block of the craft, given from the helm at launch, and click it. */
    private void botUse(Player player, Craft craft, int dx, int dy, int dz) throws Exception {
        // Aimed as a player sees it, from the driver's stair. The craft has not turned in these tests.
        double x = dx + 0.5 - 0.5;
        double y = dy + 0.4 - (0.5 - 0.6 + 1.62);
        double z = dz + 0.5 - -0.5;
        float[] look = {(float) Math.toDegrees(Math.atan2(-x, z)),
            (float) -Math.toDegrees(Math.atan2(y, Math.hypot(x, z)))};
        bot(player, "look " + look[0] + " " + look[1]);
        ticks(3);
        bot(player, "use " + craft.clickBox().getEntityId());
        ticks(5);
    }

    private void player() throws Exception {
        loadAround(0, 100, 220);
        sync(() -> {
            fill(-12, -1, -10, 12, -1, 200, Material.GRAY_CONCRETE);
            placeCar(0, 0);
            return null;
        });
        Player player = null;
        for (int i = 0; i < 25 && player == null; i++) {
            ticks(20);
            player = sync(() -> Bukkit.getOnlinePlayers().stream().findFirst().orElse(null));
        }
        if (player == null) {
            throw new IllegalStateException("no client joined");
        }
        Player pilot = player;
        sync(() -> {
            pilot.setGameMode(org.bukkit.GameMode.SURVIVAL);
            pilot.setInvulnerable(true);
            pilot.setAllowFlight(false);
            return pilot.teleport(new Location(world, -0.5, ground, 3.5));
        });
        ticks(60);
        // Writing the sign.
        sync(() -> {
            BlockData blank = at(1, 2, 3).getBlockData();
            at(1, 2, 3).setType(Material.AIR, false);
            at(1, 2, 3).setBlockData(blank, false);
            pilot.openSign((Sign) at(1, 2, 3).getState(), Side.FRONT);
            return null;
        });
        ticks(5);
        bot(pilot, "sign 1 " + (ground + 2) + " 3 [movable] CAR Mine");
        ticks(10);
        check(sync(() -> {
            var front = ((Sign) at(1, 2, 3).getState()).getSide(Side.FRONT);
            var plain = PlainTextComponentSerializer.plainText();
            return plain.serialize(front.line(0)).equals("[Movable]") && plain.serialize(front.line(1)).equals("car");
        }), "a sign written by a player becomes a helm");

        String helm = "click 1 " + (ground + 2) + " 3";

        fenced = true;
        bot(pilot, helm);
        ticks(10);
        check(probes > 0 && crafts.crafts().isEmpty() && sync(() -> at(1, 1, 3).getType() == Material.RED_CONCRETE), "a protected car stays put");
        fenced = false;

        bot(pilot, helm);
        for (int i = 0; i < 40 && sync(() -> crafts.carrying(pilot)) == null; i++) {
            ticks(2);
        }
        Craft car = sync(() -> crafts.carrying(pilot));
        check(car != null && pilot.getUniqueId().equals(car.pilot()), "clicking the helm launches and seats the pilot");
        check(car.record().owner.equals(pilot.getUniqueId()) && car.record().name.equals("Mine"), "the pilot owns it and named it");
        check(sync(() -> Math.abs(pilot.getLocation().getZ() - 2.5) < 0.01), "on the stair by the helm");
        ticks(20);

        removeAnimals();
        bot(pilot, "reset");
        bot(pilot, "input forward");
        ticks(100);
        long[] straight = botReport(pilot, "straight");
        check(sync(() -> car.motion().z > 45), "W drives the car, z=" + (int) car.motion().z);
        check(sync(() -> Math.abs(pilot.getLocation().getZ() - (car.motion().z - 0.5)) < 1.2), "the pilot moves with it");
        check(straight[0] == 0, "the client's camera was never taken over");
        check(straight[1] / 5 < 1000, "driving straight sends one player " + straight[1] / 5 + " bytes/s, under 1000");

        bot(pilot, "input shift");
        ticks(3);
        ticks(10);
        check(sync(() -> crafts.carrying(pilot)) == car, "one long sneak at speed only warns");
        bot(pilot, "input forward");
        ticks(3);

        botUse(pilot, car, 0, 0, -3);
        check(sync(() -> {
            Inventory top = pilot.getOpenInventory().getTopInventory();
            boolean cargo = top.getSize() == 54 && top.contains(Material.DIAMOND, 5);
            if (cargo) {
                top.setItem(10, new ItemStack(Material.EMERALD, 3));
            }
            pilot.closeInventory();
            return cargo;
        }), "the chest opens on the move, both halves");
        botUse(pilot, car, -1, 0, -2);
        ticks(2);

        bot(pilot, "input left forward");
        ticks(10);
        bot(pilot, "reset");
        ticks(40);
        long[] turning = botReport(pilot, "turning");
        check(turning[1] / 2 < 8000, "turning sends " + turning[1] / 2 + " bytes/s, under 8000");
        check(turning[0] == 0, "nor while turning");
        bot(pilot, "input jump");
        ticks(60);
        check(sync(() -> car.motion().still()), "space brakes");
        bot(pilot, "input");
        ticks(2);
        bot(pilot, "input shift");
        ticks(5);
        check(sync(() -> !pilot.isInsideVehicle() && car.pilot() == null), "sneak gets off a standing car");
        bot(pilot, "input");
        ticks(60);
        check(car.record().state == CraftRecord.State.DOCKED, "it docks itself");
        CraftRecord.Site site = car.record().site();
        check(sync(() -> {
            for (Block block : nearby(site, 5)) {
                if (block.getState(false) instanceof Chest chest && chest.getBlockInventory().contains(Material.EMERALD, 3)) {
                    return true;
                }
            }
            return false;
        }), "with what was put in the chest");
        check(sync(() -> nearby(site, 5).stream().anyMatch(b ->
            b.getBlockData() instanceof org.bukkit.block.data.type.Gate gate && gate.isOpen())), "and the gate left open");

        sync(() -> pilot.teleport(new Location(world, site.x() + 0.5, site.y() + 1, site.z() + 0.5)));
        ticks(20);
        bot(pilot, "click " + site.x() + " " + site.y() + " " + site.z());
        for (int i = 0; i < 40 && sync(() -> crafts.carrying(pilot)) == null; i++) {
            ticks(2);
        }
        check(sync(() -> crafts.carrying(pilot)) != null, "it can be driven again");
        bot(pilot, "input forward");
        ticks(20);
        bot(pilot, "quit");
        ticks(60);
        check(!pilot.isOnline() && crafts.crafts().isEmpty() && car.record().state == CraftRecord.State.DOCKED,
            "leaving the server docks the car");
        check(count(Display.class) == 0, "and leaves nothing behind");
    }

    private List<Block> nearby(CraftRecord.Site site, int radius) {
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

    // Crash and recovery.

    private void crash() throws Exception {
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
        getLogger().info("SELFTEST PASSED crash");
        Thread.sleep(500);
        Runtime.getRuntime().halt(0);
    }

    private void recover() throws Exception {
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

    // Measuring.

    /** The limits are two to three times what a 4-core cloud machine needs, to catch mistakes and not noise. */
    private void performance() throws Exception {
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
            var watch = sync(() -> Bukkit.getScheduler().runTaskTimer(this,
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
        var watch = sync(() -> Bukkit.getScheduler().runTaskTimer(this, () -> sum[0] += crafts.lastMillis(), 1, 1));
        ticks(ticks);
        return sync(() -> {
            watch.cancel();
            long[] times = Bukkit.getServer().getTickTimes();
            java.util.Arrays.sort(times);
            return new double[] {sum[0] / ticks, times[times.length / 2] / 1.0e6};
        });
    }
}
