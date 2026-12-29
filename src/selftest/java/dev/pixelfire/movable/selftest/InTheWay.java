package dev.pixelfire.movable.selftest;

import dev.pixelfire.movable.craft.Craft;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Cow;

/** Mobs that vehicles run into. What happens to players is tested with real clients. */
final class InTheWay extends TestKit {
    private static final int X = 7000;
    private static final double HEALTH = 10;

    InTheWay(SelfTestPlugin plugin) {
        super(plugin);
    }

    void run() throws Exception {
        loadAround(X, 80, 230);
        plugin.scenario("a cow in front of a car setting off", this::slow);
        plugin.scenario("a cow in front of a fast car", this::fast);
        plugin.scenario("a cow in front of a plane at full speed", this::plane);
        plugin.scenario("a cow under a landing helicopter", this::landing);
        plugin.scenario("a cow beside a craft turning on the spot", this::turning);
        plugin.scenario("a cow where a craft docks", this::docking);
        plugin.scenario("another plugin protects the cow", this::vetoed);
    }

    /** One that stands where it is put, but falls and can be pushed. */
    private Cow cow(double x, double y, double z) throws Exception {
        Cow cow = sync(() -> world.spawn(new Location(world, x, ground + y, z), Cow.class, c -> {
            c.setAdult();
            c.setAware(false);
        }));
        ticks(5);
        return cow;
    }

    private boolean inOpenAir(Cow cow) throws Exception {
        return sync(() -> cow.getLocation().add(0, 0.1, 0).getBlock().isPassable() && cow.getEyeLocation().getBlock().isPassable());
    }

    private Craft car(int x) throws Exception {
        Craft car = launched(sync(() -> cart(x, 0, false)), "car", "Pusher");
        fuel(car);
        return car;
    }

    private void park(Craft car) throws Exception {
        drive(car, HOLD, 0);
        check(await(() -> car.motion().still(), 30) && dock(car) == null, "and docks");
    }

    private void slow() throws Exception {
        Cow cow = cow(X + 1.9, 0, 7);
        Craft car = car(X);
        drive(car, GO, 80);
        check(sync(() -> !cow.isDead() && cow.getHealth() == HEALTH), "it is not hurt");
        check(sync(() -> Math.abs(cow.getX() - X - 1.5) > 1.5 && cow.getZ() < car.motion().z - 5), "but out of the way, "
            + tenths(cow.getX() - X - 1.5) + " blocks to the side");
        check(sync(() -> car.motion().z > 30), "and the car went on");
        park(car);
    }

    private void fast() throws Exception {
        Cow cow = cow(X + 11.2, 0, 60);
        Craft car = car(X + 10);
        drive(car, GO, 0);
        check(await(() -> car.motion().z > 70, 30), "the car drives through");
        check(sync(() -> !cow.isDead() && Math.abs(cow.getHealth() - 4) < 0.1), "the cow is hurt once, for "
            + tenths(HEALTH - cow.getHealth()));
        check(sync(() -> Math.abs(cow.getX() - X - 11.5) > 1.5), "and thrown aside, " + tenths(cow.getX() - X - 11.5));
        check(sync(() -> car.motion().speed > 0.85), "without slowing the car");
        park(car);
    }

    private void plane() throws Exception {
        Block helm = sync(() -> {
            fill(X + 40, 1, 0, X + 40, 2, 8, Material.WHITE_CONCRETE);
            fill(X + 35, 1, 4, X + 45, 1, 5, Material.WHITE_CONCRETE);
            for (int[] wheel : new int[][] {{X + 38, 4}, {X + 42, 4}, {X + 40, 0}}) {
                at(wheel[0], 0, wheel[1]).setType(Material.BLACK_WOOL, false);
            }
            at(X + 40, 3, 6).setType(Material.WHITE_CONCRETE, false);
            return helm(X + 40, 3, 5, "plane", "Bull");
        });
        Cow cow = cow(X + 40.5, 0, 200);
        Craft plane = launched(helm, "plane", "Bull");
        fuel(plane);
        drive(plane, GO, 0);
        check(await(() -> plane.motion().z > 215, 40), "it passes at " + (int) (plane.motion().speed * 20) + " blocks a second");
        check(sync(() -> cow.isDead()), "too fast to miss it, or for it to survive");
        drive(plane, HOLD, 1);
        sync(() -> {
            plane.motion().lever = 0;
            return null;
        });
        park(plane);
    }

    private void landing() throws Exception {
        Cow cow = cow(X + 61.5, 0, 2.5);
        Craft chopper = chopper(X + 60, 8, 0, "Lander");
        drive(chopper, DOWN, 60);
        check(sync(() -> chopper.motion().y - ground < 0.6), "it lands");
        check(sync(() -> !cow.isDead() && cow.getHealth() == HEALTH), "without hurting the cow");
        check(sync(() -> Math.hypot(cow.getX() - X - 61.5, cow.getZ() - 2.5) > 1.5), "which is beside it now");
        check(dock(chopper) == null, "it docks");
        check(inOpenAir(cow), "and the cow is not inside it");
    }

    private void turning() throws Exception {
        Block helm = sync(() -> {
            fill(X + 90, 0, 0, X + 90, 1, 20, Material.WHITE_WOOL);
            at(X + 90, 2, 11).setType(Material.WHITE_WOOL, false);
            return helm(X + 90, 2, 10, "helicopter", "Sweeper");
        });
        Craft craft = launched(helm, "helicopter", "Sweeper");
        fuel(craft);
        // Turning right from south swings the far end towards west.
        Cow near = cow(X + 87.5, 0, 19);
        Cow middle = cow(X + 94.5, 0, 10.5);
        double x = near.getX();
        double z = near.getZ();
        double still = middle.getX();
        drive(craft, new dev.pixelfire.movable.core.motion.Controls(false, false, false, true, false, false), 10);
        drive(craft, HOLD, 20);
        check(sync(() -> Math.hypot(near.getX() - x, near.getZ() - z) > 1), "the end of it sweeps a cow away");
        check(sync(() -> middle.getX() == still), "and leaves one alone that it does not reach");
        check(dock(craft) == null, "and docks");
        check(inOpenAir(near) && inOpenAir(middle), "with both outside");
    }

    private void docking() throws Exception {
        Craft car = car(X + 110);
        drive(car, HOLD, 5);
        Cow cow = cow(X + 111.5, 0.2, 0.8);
        check(dock(car) == null, "it docks");
        ticks(60);
        check(sync(() -> !cow.isDead() && cow.getHealth() == HEALTH) && inOpenAir(cow), "and whoever stood there is moved out, not buried");
    }

    private void vetoed() throws Exception {
        Cow cow = cow(X + 131.5, 0, 40);
        double x = cow.getX();
        Craft car = car(X + 130);
        plugin.untouchable = true;
        drive(car, GO, 0);
        check(await(() -> car.motion().z > 55, 30), "the car drives through");
        plugin.untouchable = false;
        check(sync(() -> cow.getHealth() == HEALTH && cow.getX() == x), "the cow is neither hurt nor moved");
        park(car);
        sync(() -> {
            Bukkit.getWorlds().getFirst().getEntitiesByClass(Cow.class).forEach(Cow::remove);
            return null;
        });
    }
}
