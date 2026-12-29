package dev.pixelfire.movable.selftest;

import dev.pixelfire.movable.core.motion.Controls;
import dev.pixelfire.movable.core.store.CraftRecord;
import dev.pixelfire.movable.craft.Craft;
import dev.pixelfire.movable.craft.Refusal;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.Chest;
import org.bukkit.block.Container;
import org.bukkit.block.Jukebox;
import org.bukkit.block.Sign;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.sign.Side;
import org.bukkit.entity.Cow;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Item;
import org.bukkit.inventory.ItemStack;

/** Every kind of vehicle on its own: launch, move, dock, and what must not happen. */
final class Vehicles extends TestKit {
    Vehicles(SelfTestPlugin plugin) {
        super(plugin);
    }

    void car() throws Exception {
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

    void boat() throws Exception {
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

    void submarine() throws Exception {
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

    void plane() throws Exception {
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

    void train() throws Exception {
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

    void refusals() throws Exception {
        loadAround(0, -100, 40);
        sync(() -> {
            fill(-3, 0, -103, 3, 3, -97, Material.OAK_PLANKS);
            helm(0, 2, -104, "airship", "Brick");
            return null;
        });
        check(launch(at(0, 2, -104), "airship", "Brick") instanceof Refusal r && r.key().equals("missing-blocks"), "an airship needs wool");
        check(launch(at(0, 2, -104), "boat", "Brick") instanceof Refusal r && r.key().equals("no-water"), "a boat needs water");
        check(launch(at(0, 2, -104), "train", "Brick") instanceof Refusal r && r.key().equals("no-rail"), "a train needs rails");
        plugin.veto = true;
        check(launch(at(0, 2, -104), "helicopter", "Brick") instanceof Refusal r && r.key().equals("refused"), "other plugins can refuse");
        plugin.veto = false;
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
        plugin.veto = true;
        check(dock(heli) != null && heli.isActive(), "a refused dock leaves the craft in the air");
        plugin.veto = false;
        sync(() -> {
            world.getEntitiesByClass(Display.class).forEach(Entity::remove);
            return null;
        });
        ticks(3);
        check(count(Display.class) >= heli.visibleBlocks(), "killed displays are drawn again");
        check(dock(heli) == null, "helicopter docked in the air");
    }

    void rebuildAndStow() throws Exception {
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
}
