package dev.pixelfire.movable.selftest;

import dev.pixelfire.movable.craft.Craft;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.Block;

/** Several vehicles at once: side by side, into each other, and into parked ones. */
final class Traffic extends TestKit {
    private static final int X = 1000;

    Traffic(SelfTestPlugin plugin) {
        super(plugin);
    }

    void run() throws Exception {
        loadAround(X, 60, 170);
        plugin.scenario("eight cars at once", this::fleet);
        plugin.scenario("head-on", this::headOn);
        plugin.scenario("into the back of a stopped car", this::rearEnd);
        plugin.scenario("into a parked car", this::parked);
        plugin.scenario("passing with a block to spare", this::passing);
        plugin.scenario("two trains on one track", this::trains);
        plugin.scenario("landing a helicopter on a ship", this::landing);
        plugin.scenario("two unknown crafts that touch", this::merged);
        plugin.scenario("two parked cars touching", this::touching);
    }

    private static double gap(Craft a, Craft b) {
        return Math.abs(a.motion().z - b.motion().z);
    }

    private void fleet() throws Exception {
        List<Block> helms = new ArrayList<>();
        List<Craft> fleet = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            int x = X - 60 + i * 6;
            helms.add(sync(() -> cart(x, 0, false)));
        }
        List<CompletableFuture<Object>> launches = new ArrayList<>();
        sync(() -> {
            for (Block helm : helms) {
                CompletableFuture<Object> done = new CompletableFuture<>();
                launches.add(done);
                crafts.launch(helm, crafts.types().get("car"), "Fleet", null, done::complete);
            }
            return null;
        });
        for (CompletableFuture<Object> launch : launches) {
            Craft craft = (Craft) launch.get(60, TimeUnit.SECONDS);
            fuel(craft);
            fleet.add(craft);
        }
        check(fleet.stream().allMatch(c -> c.record().cells.length == CART), "all eight launch, each with its own blocks");
        sync(() -> {
            fleet.forEach(c -> c.remoteControls(GO));
            return null;
        });
        ticks(80);
        check(sync(() -> fleet.stream().allMatch(c -> c.motion().z > 30)), "all eight drive");
        sync(() -> {
            fleet.forEach(c -> c.remoteControls(HOLD));
            return null;
        });
        ticks(120);
        List<CompletableFuture<Object>> docks = new ArrayList<>();
        sync(() -> {
            for (Craft craft : fleet) {
                CompletableFuture<Object> done = new CompletableFuture<>();
                docks.add(done);
                crafts.dock(craft, null, refusal -> done.complete(refusal == null));
            }
            return null;
        });
        boolean all = true;
        for (CompletableFuture<Object> dock : docks) {
            all &= (Boolean) dock.get(60, TimeUnit.SECONDS);
        }
        check(all, "all eight dock in the same moment");
        int z = sync(() -> (int) fleet.getFirst().motion().z);
        check(sync(() -> blocks(X - 62, 0, z - 40, X - 10, 3, z + 40, Material.RED_CONCRETE)) == 8 * 16, "no block is lost or doubled");
    }

    private Craft[] facing(int x, int distance) throws Exception {
        Block a = sync(() -> cart(x, 0, false));
        Block b = sync(() -> cart(x, distance, true));
        Craft[] pair = {launched(a, "car", "South"), launched(b, "car", "North")};
        fuel(pair[0]);
        fuel(pair[1]);
        return pair;
    }

    private void headOn() throws Exception {
        Craft[] cars = facing(X, 50);
        check(sync(() -> Math.abs(Math.abs(cars[1].motion().heading) - 180) < 0.01), "one faces north");
        drive(cars[0], GO, 0);
        drive(cars[1], GO, 100);
        double gap = sync(() -> gap(cars[0], cars[1]));
        check(gap > 4.5 && gap < 7, "they stop at each other's bumpers, " + tenths(gap) + " apart");
        drive(cars[1], HOLD, 0);
        drive(cars[0], BACK, 60);
        check(sync(() -> gap(cars[0], cars[1])) > gap + 5, "and can back away");
        check(dock(cars[0]) == null && dock(cars[1]) == null, "and dock");
    }

    private void rearEnd() throws Exception {
        Block a = sync(() -> cart(X + 10, 0, false));
        Block b = sync(() -> cart(X + 10, 40, false));
        Craft moving = launched(a, "car", "Moving");
        Craft stopped = launched(b, "car", "Stopped");
        fuel(moving);
        drive(stopped, HOLD, 1);
        double before = sync(() -> stopped.motion().z);
        drive(moving, GO, 100);
        double gap = sync(() -> gap(moving, stopped));
        check(gap > 4.5 && gap < 7, "it stops behind it, " + tenths(gap) + " apart");
        check(sync(() -> stopped.motion().z) == before, "the stopped car is not moved");
        check(dock(moving) == null && dock(stopped) == null, "both dock");
    }

    private void parked() throws Exception {
        Block a = sync(() -> cart(X + 20, 0, false));
        sync(() -> cart(X + 20, 40, false));
        Craft moving = launched(a, "car", "Moving");
        fuel(moving);
        drive(moving, GO, 100);
        double z = sync(() -> moving.motion().z);
        check(z > 34 && z < 38, "it stops at the parked car, z=" + tenths(z));
        check(sync(() -> blocks(X + 20, 0, 40, X + 22, 3, 44, Material.RED_CONCRETE)) == 16, "which is unharmed");
        check(dock(moving) == null, "and docks behind it");
    }

    private void passing() throws Exception {
        Block a = sync(() -> cart(X + 30, 0, false));
        Block b = sync(() -> cart(X + 34, 50, true));
        Craft one = launched(a, "car", "One");
        Craft two = launched(b, "car", "Two");
        fuel(one);
        fuel(two);
        drive(one, GO, 0);
        drive(two, GO, 80);
        check(sync(() -> one.motion().z > 40 && two.motion().z < 10), "they pass each other");
        drive(one, HOLD, 0);
        drive(two, HOLD, 100);
        check(dock(one) == null && dock(two) == null, "both dock");
    }

    private void trains() throws Exception {
        int x = X + 50;
        Block[] helms = sync(() -> {
            for (int z = 0; z < 90; z++) {
                at(x, 0, z).setBlockData(Bukkit.createBlockData("rail[shape=north_south]"), false);
            }
            return new Block[] {engine(x, 4), engine(x, 40)};
        });
        Craft rear = launched(helms[0], "train", "Rear");
        Craft front = launched(helms[1], "train", "Front");
        fuel(rear);
        fuel(front);
        drive(front, HOLD, 0);
        drive(rear, GO, 100);
        double gap = sync(() -> gap(rear, front));
        check(gap > 7.5 && gap < 10, "the second train stops behind the first, " + tenths(gap) + " apart");
        drive(front, GO, 60);
        drive(rear, GO, 60);
        check(sync(() -> rear.motion().z > 40), "and follows when it leaves");
        drive(rear, HOLD, 0);
        sync(() -> rear.motion().lever = 0);
        ticks(100);
        check(dock(rear) == null && dock(front) == null, "both dock on the rails");
    }

    private Block engine(int x, int z) {
        fill(x - 1, 1, z, x + 1, 1, z + 7, Material.IRON_BLOCK);
        at(x, 2, z + 5).setType(Material.IRON_BLOCK, false);
        return helm(x, 2, z + 4, "train", "Engine");
    }

    private void landing() throws Exception {
        Block[] helms = sync(() -> {
            fill(X + 70, 0, 0, X + 100, 0, 60, Material.STONE);
            fill(X + 70, 1, 0, X + 100, 4, 60, Material.STONE);
            fill(X + 71, 1, 1, X + 99, 4, 59, Material.WATER);
            fill(X + 80, 4, 10, X + 90, 5, 40, Material.OAK_PLANKS);
            at(X + 85, 6, 38).setType(Material.OAK_PLANKS, false);
            Block ship = helm(X + 85, 6, 37, "ship", "Carrier");
            fill(X + 84, 20, 20, X + 86, 21, 24, Material.WHITE_WOOL);
            at(X + 85, 22, 23).setType(Material.WHITE_WOOL, false);
            return new Block[] {ship, helm(X + 85, 22, 22, "helicopter", "Chopper")};
        });
        Craft ship = launched(helms[0], "ship", "Carrier");
        Craft chopper = launched(helms[1], "helicopter", "Chopper");
        fuel(ship);
        fuel(chopper);
        drive(ship, HOLD, 0);
        drive(chopper, DOWN, 120);
        double height = sync(() -> chopper.motion().y - ground);
        check(height >= 5.4 && height <= 6.6, "it comes to rest on the deck, at " + tenths(height) + " and not in it");
        drive(chopper, UP, 40);
        check(sync(() -> chopper.motion().y - ground) > height + 5, "and takes off again");
        check(dock(chopper) == null && dock(ship) == null, "both dock");
    }

    private void merged() throws Exception {
        // Two helicopters built side by side, neither launched before.
        Block[] helms = sync(() -> {
            fill(X + 110, 10, 0, X + 112, 11, 4, Material.WHITE_WOOL);
            at(X + 111, 12, 3).setType(Material.WHITE_WOOL, false);
            fill(X + 113, 10, 0, X + 115, 11, 4, Material.BLACK_WOOL);
            at(X + 114, 12, 3).setType(Material.BLACK_WOOL, false);
            return new Block[] {helm(X + 111, 12, 2, "helicopter", "White")};
        });
        Craft white = launched(helms[0], "helicopter", "White");
        // Launching took both, as they touch and neither was known. That is one craft of twice the size.
        check(white.record().cells.length == 2 * (30 + 1) + 1, "unknown crafts that touch are one craft, "
            + white.record().cells.length + " blocks");
        check(dock(white) == null, "which docks");
    }

    private void touching() throws Exception {
        Block a = sync(() -> cart(X + 130, 0, false));
        Block b = sync(() -> cart(X + 137, 0, false));
        Craft left = launched(a, "car", "Left");
        check(dock(left) == null, "left is known");
        Craft right = launched(b, "car", "Right");
        fuel(right);
        // Slide it over so that they touch.
        sync(() -> right.motion().x -= 4);
        ticks(2);
        check(dock(right) == null, "right parks against it");
        check(sync(() -> at(X + 133, 1, 2).getType()) == Material.RED_CONCRETE, "with no gap");
        Craft again = launched(a, "car", "Left");
        check(again.record().cells.length == CART, "and only left leaves when left is launched");
        check(dock(again) == null, "and comes back");
    }
}
