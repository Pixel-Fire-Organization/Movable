package dev.pixelfire.movable.selftest;

import dev.pixelfire.movable.core.store.CraftRecord;
import dev.pixelfire.movable.craft.Craft;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.Container;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.ItemStack;

/** Two real clients: Tester, who owns the vehicles, and Guest, who does not. */
final class Multiplayer extends Players {
    private static final int X = 1000;

    private Player host;
    private Player guest;

    Multiplayer(SelfTestPlugin plugin) {
        super(plugin);
    }

    void run() throws Exception {
        host = joined("Tester");
        guest = joined("Guest");
        loadAround(X + 60, 60, 150);
        plugin.scenario("a passenger who is not trusted", () -> passenger(X));
        plugin.scenario("jumping off at speed", () -> jumping(X + 12));
        plugin.scenario("standing in the road", () -> inTheRoad(X + 112));
        plugin.scenario("standing in the road where players cannot be hurt", () -> peace(X + 120));
        plugin.scenario("dying at the controls", () -> dying(X + 24));
        plugin.scenario("teleporting away from the controls", () -> teleporting(X + 36));
        plugin.scenario("launching a second car", () -> second(X + 48));
        plugin.scenario("taking a car apart and adding to it", () -> rebuilding(X + 64));
        plugin.scenario("launching while someone has the chest open", () -> chestOpen(X + 76));
        plugin.scenario("stopping on protected land", () -> protectedLand(X + 88));
        plugin.scenario("exploring by helicopter", () -> exploring(3000, false));
        plugin.scenario("exploring by helicopter, server struggling", () -> exploring(3600, true));
        plugin.scenario("the driver leaves the server with a passenger aboard", () -> driverQuits(X + 100));
    }

    private Block cartWithBarrel(int x) throws Exception {
        return sync(() -> {
            Block helm = cart(x, 0, false);
            at(x + 2, 2, 0).setType(Material.BARREL, false);
            ((Container) at(x + 2, 2, 0).getState(false)).getInventory().setItem(4, new ItemStack(Material.GOLD_INGOT, 5));
            return helm;
        });
    }

    /** Has someone stand on the car in front of its sign and click it. Returns the craft, or null. */
    private Craft launchBy(Player player, Block helm) throws Exception {
        stand(player, helm.getX() + 0.5, helm.getY() - ground, helm.getZ() - 0.5, 0, 0);
        bot(player, "click " + helm.getX() + " " + helm.getY() + " " + helm.getZ());
        if (!await(() -> crafts.carrying(player) != null && crafts.carrying(player).isActive(), 5)) {
            return null;
        }
        Craft craft = sync(() -> crafts.carrying(player));
        fuel(craft);
        return craft;
    }

    /** Clicks a block of a craft that has not turned, given from its helm. */
    private void use(Player player, Craft craft, int dx, int dy, int dz) throws Exception {
        float[] look = sync(() -> {
            Location eye = player.getEyeLocation();
            double x = craft.motion().x + dx - eye.getX();
            double y = craft.motion().y + 2.5 + dy - eye.getY();
            double z = craft.motion().z + dz - eye.getZ();
            return new float[] {(float) Math.toDegrees(Math.atan2(-x, z)),
                (float) -Math.toDegrees(Math.atan2(y, Math.hypot(x, z)))};
        });
        bot(player, "look " + look[0] + " " + look[1]);
        ticks(3);
        bot(player, "use " + craft.clickBox().getEntityId());
        ticks(5);
    }

    private boolean docks(Craft craft) throws Exception {
        return await(() -> craft.record().state == CraftRecord.State.DOCKED && !craft.isActive(), 15);
    }

    private void passenger(int x) throws Exception {
        Block helm = cartWithBarrel(x);
        stand(guest, x + 0.5, 2, 0.5, 0, 0);
        Craft car = launchBy(host, helm);
        check(car != null && sync(() -> crafts.carrying(guest)) == car, "whoever stands on the car comes along");
        bot(guest, "reset");
        bot(host, "input forward");
        ticks(60);
        check(sync(() -> car.motion().z > 25 && guest.getLocation().distance(host.getLocation()) < 4), "and stays aboard at speed");
        check(botReport(guest, "passenger")[0] == 0, "with their camera left alone");
        bot(host, "input jump");
        ticks(40);
        use(guest, car, 1, 0, -2);
        check(sync(() -> guest.getOpenInventory().getTopInventory().getType()) == InventoryType.CRAFTING, "they cannot look in the barrel");
        use(guest, car, 0, 0, 0);
        check(host.getUniqueId().equals(car.pilot()), "or take the wheel from the driver");
        sync(() -> host.performCommand("movable trust Guest"));
        use(guest, car, 1, 0, -2);
        check(sync(() -> guest.getOpenInventory().getTopInventory().contains(Material.GOLD_INGOT, 5)), "until they are trusted");
        sync(() -> {
            guest.closeInventory();
            return null;
        });
        bot(host, "input shift");
        ticks(5);
        bot(host, "input");
        use(guest, car, 0, 0, 0);
        check(guest.getUniqueId().equals(car.pilot()), "then they can take over when the driver gets off");
        double z = car.motion().z;
        bot(guest, "input forward");
        ticks(30);
        check(car.motion().z > z + 5, "and drive");
        bot(guest, "input jump");
        ticks(40);
        bot(guest, "input shift");
        ticks(5);
        bot(guest, "input");
        check(docks(car), "it docks after them");
    }

    private void jumping(int x) throws Exception {
        Block helm = cartWithBarrel(x);
        stand(guest, x + 0.5, 2, 0.5, 0, 0);
        Craft car = launchBy(host, helm);
        vulnerable(guest, 20);
        bot(host, "input forward");
        ticks(40);
        bot(guest, "input shift");
        ticks(4);
        bot(guest, "input");
        ticks(4);
        check(sync(() -> crafts.carrying(guest)) == car, "once is a warning");
        bot(guest, "input shift");
        ticks(4);
        bot(guest, "input");
        double z = sync(() -> guest.getLocation().getZ());
        ticks(20);
        check(sync(() -> !guest.isInsideVehicle() && !guest.isDead() && Math.abs(guest.getLocation().getZ() - z) < 3), "twice and they are off, and stay behind");
        check(sync(() -> car.motion().z > z + 10), "while the car goes on");
        check(sync(() -> guest.getHealth()) == 20, "and they were not run over by the car they left");
        sync(() -> {
            guest.setInvulnerable(true);
            return null;
        });
        stop(host);
        check(docks(car), "and docks later");
    }

    private void vulnerable(Player player, double health) throws Exception {
        sync(() -> {
            player.setInvulnerable(false);
            player.setHealth(health);
            player.setFoodLevel(10);
            return null;
        });
    }

    /** Puts Guest in the way and has Tester drive at them. Returns how far they were moved. */
    private double runOver(int x, double health) throws Exception {
        Block helm = cartWithBarrel(x);
        stand(guest, x + 1.2, 0, 40.5, 180, 0);
        vulnerable(guest, health);
        Craft car = launchBy(host, helm);
        double from = sync(() -> guest.getLocation().getX());
        bot(host, "input forward");
        check(await(() -> car.motion().z > 50, 10), "the car does not stop for them");
        ticks(10);
        double moved = sync(() -> Math.abs(guest.getLocation().getX() - from));
        stop(host);
        check(docks(car), "it docks further on");
        return moved;
    }

    private void inTheRoad(int x) throws Exception {
        double moved = runOver(x, 20);
        double health = sync(() -> guest.getHealth());
        check(moved > 1, "they are thrown aside, " + tenths(moved) + " blocks");
        check(health > 12 && health < 16, "and lose three hearts, " + tenths(20 - health));
        runOver(x + 4, 3);
        check(plugin.lastDeath.contains("Guest was run over by Tester"), "with too little health it kills them: " + plugin.lastDeath);
        check(await(() -> !guest.isDead(), 10), "they respawn");
        sync(() -> {
            guest.setInvulnerable(true);
            return null;
        });
    }

    private void peace(int x) throws Exception {
        sync(() -> {
            world.setPVP(false);
            return null;
        });
        double moved = runOver(x, 20);
        check(sync(() -> guest.getHealth()) == 20, "with PvP off they are not hurt");
        check(moved > 1, "but still moved out of the way, " + tenths(moved));
        sync(() -> {
            world.setPVP(true);
            guest.setInvulnerable(true);
            return null;
        });
    }

    private void stop(Player driver) throws Exception {
        bot(driver, "input jump");
        ticks(40);
        bot(driver, "input shift");
        ticks(4);
        bot(driver, "input");
    }

    private void dying(int x) throws Exception {
        Craft car = launchBy(host, cartWithBarrel(x));
        bot(host, "input forward");
        ticks(30);
        sync(() -> {
            host.setHealth(0);
            return null;
        });
        check(docks(car), "the car rolls to a stop and docks");
        check(await(() -> !host.isDead(), 10), "the driver respawns");
        check(sync(() -> !host.isInsideVehicle()), "and is not dragged back to it");
        bot(host, "input");
        check(goldIn(car) == 5, "nothing is lost from the car");
    }

    private int goldIn(Craft car) throws Exception {
        return sync(() -> {
            int gold = 0;
            for (Block block : nearby(car.record().site(), 5)) {
                if (block.getState(false) instanceof Container container) {
                    for (ItemStack item : container.getInventory().all(Material.GOLD_INGOT).values()) {
                        gold += item.getAmount();
                    }
                }
            }
            return gold;
        });
    }

    private void teleporting(int x) throws Exception {
        Craft car = launchBy(host, cartWithBarrel(x));
        bot(host, "input forward");
        ticks(30);
        sync(() -> host.teleport(new Location(world, X, ground, -30)));
        ticks(10);
        check(sync(() -> !host.isInsideVehicle() && host.getLocation().getZ() < -25), "they get where they wanted");
        bot(host, "input");
        check(docks(car), "and the car docks by itself");
    }

    private void second(int x) throws Exception {
        Block first = cartWithBarrel(x);
        Block other = sync(() -> cart(x + 4, 0, false));
        Craft car = launchBy(host, first);
        bot(host, "click " + other.getX() + " " + other.getY() + " " + other.getZ());
        ticks(20);
        check(crafts.crafts().size() == 1 && sync(() -> crafts.carrying(host)) == car, "one at a time, as the limit says");
        check(sync(() -> blocks(x + 4, 0, 0, x + 6, 3, 4, Material.RED_CONCRETE)) == 16, "the second stays parked");
        stop(host);
        check(docks(car), "the first docks");
        check(launchBy(host, other) != null, "and then the second can go");
        Craft next = sync(() -> crafts.carrying(host));
        stop(host);
        check(docks(next), "and dock");
    }

    private void rebuilding(int x) throws Exception {
        Block helm = sync(() -> cart(x, 0, false));
        Craft car = launchBy(host, helm);
        stop(host);
        check(docks(car), "a car of " + car.record().cells.length + " blocks");
        CraftRecord.Site site = car.record().site();
        Block sign = sync(() -> world.getBlockAt(site.x(), site.y(), site.z()));
        stand(host, sign.getX() + 0.5, sign.getY() - ground, sign.getZ() - 1.3, 0, 27);
        sync(() -> host.breakBlock(sign.getRelative(-1, -1, -2)));
        sync(() -> {
            sign.getRelative(1, 0, 0).setType(Material.GLASS, false);
            sign.getRelative(1, 1, 0).setType(Material.GLASS, false);
            return null;
        });
        Craft again = launchBy(host, sign);
        check(again.record().cells.length == CART - 1, "goes without the block that was broken and the glass that was added");
        stop(host);
        check(docks(again), "docks");
        CraftRecord.Site now = again.record().site();
        stand(host, now.x() + 0.5, now.y() - ground, now.z() - 1.3, 0, 27);
        sync(() -> host.performCommand("movable refit"));
        ticks(10);
        check(again.record().cells.length == CART + 1, "after a refit the glass is part of it, " + again.record().cells.length);
        sync(() -> host.breakBlock(world.getBlockAt(now.x(), now.y(), now.z())));
        ticks(2);
        check(movable.store().get(again.record().id) == null, "breaking the helm makes it blocks again");
    }

    private void chestOpen(int x) throws Exception {
        Block helm = cartWithBarrel(x);
        stand(guest, x + 4.5, 0, 0.5, 90, 0);
        sync(() -> guest.openInventory(((Container) at(x + 2, 2, 0).getState(false)).getInventory()));
        ticks(5);
        Craft car = launchBy(host, helm);
        check(car != null && sync(() -> guest.getOpenInventory().getTopInventory().getType()) == InventoryType.CRAFTING, "it is closed for them");
        stop(host);
        check(docks(car) && goldIn(car) == 5, "and holds what it held");
    }

    private void protectedLand(int x) throws Exception {
        Craft car = launchBy(host, cartWithBarrel(x));
        bot(host, "input forward");
        ticks(20);
        plugin.fenced = true;
        stop(host);
        check(await(() -> car.record().state == CraftRecord.State.STOWED, 20), "it cannot dock there and is stowed");
        sync(() -> host.performCommand("movable recall"));
        ticks(10);
        check(car.record().state == CraftRecord.State.STOWED, "or be recalled there");
        plugin.fenced = false;
        sync(() -> host.performCommand("movable recall"));
        check(docks(car) && goldIn(car) == 5, "but comes back whole once it may");
    }

    private void exploring(int x, boolean struggling) throws Exception {
        loadAround(x, 0, 20);
        Block helm = sync(() -> {
            fill(x, 0, 0, x + 2, 1, 4, Material.WHITE_WOOL);
            at(x + 1, 2, 3).setType(Material.WHITE_WOOL, false);
            return helm(x + 1, 2, 2, "helicopter", "Scout");
        });
        stand(host, x + 1.5, 2, 1.5, 0, 0);
        ticks(40);
        Craft craft = launchBy(host, helm);
        try (AutoCloseable ignored = struggling ? stress() : () -> { }) {
            bot(host, "input jump");
            ticks(40);
            bot(host, "reset");
            bot(host, "input forward");
            ticks(50);
            bot(host, "input");
            check(await(() -> craft.motion().z > 260, 60), "they get far beyond what existed, hands off the throttle");
            double behind = sync(() -> craft.motion().z - host.getLocation().getZ());
            // Under load movement is sent less often, and a tick is a block at this speed.
            check(sync(() -> host.isOnline() && crafts.carrying(host) == craft) && Math.abs(behind) < 8,
                "still aboard, " + tenths(behind) + " from the middle");
            check(botReport(host, struggling ? "exploring, struggling" : "exploring")[0] == 0, "with their camera left alone");
        }
        sync(() -> {
            craft.motion().lever = 0;
            craft.motion().speed = 0;
            return null;
        });
        ticks(5);
        bot(host, "input shift");
        ticks(4);
        bot(host, "input");
        check(docks(craft), "and dock where they are");
    }

    private void driverQuits(int x) throws Exception {
        Block helm = cartWithBarrel(x);
        stand(host, x + 0.5, 2, 0.5, 0, 0);
        Craft car = launchBy(guest, helm);
        check(car != null && sync(() -> crafts.carrying(host)) == car, "both are aboard");
        bot(guest, "input forward");
        ticks(30);
        bot(guest, "quit");
        check(docks(car) && !guest.isOnline(), "the car stops and docks");
        check(sync(() -> !host.isInsideVehicle() && !host.isDead() && host.getLocation().getBlock().isPassable()
            && host.getEyeLocation().getBlock().isPassable()), "the passenger stands on it and not in it");
        check(goldIn(car) == 5, "with everything in it");
    }
}
