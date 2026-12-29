package dev.pixelfire.movable.selftest;

import dev.pixelfire.movable.core.store.CraftRecord;
import dev.pixelfire.movable.craft.Craft;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.Chest;
import org.bukkit.block.Sign;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.sign.Side;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

/** Real network clients: see tools/testbot. */
class Players extends TestKit {
    Players(SelfTestPlugin plugin) {
        super(plugin);
    }

    /** Waits for a client to join and makes an ordinary player of it. */
    Player joined(String name) throws Exception {
        if (!await(() -> Bukkit.getPlayerExact(name) != null, 40)) {
            throw new IllegalStateException(name + " did not join");
        }
        Player player = sync(() -> Bukkit.getPlayerExact(name));
        sync(() -> {
            player.setGameMode(GameMode.SURVIVAL);
            player.setInvulnerable(true);
            player.setAllowFlight(false);
            return null;
        });
        ticks(60);
        return player;
    }

    void stand(Player player, double x, double y, double z, float yaw, float pitch) throws Exception {
        sync(() -> player.teleport(new Location(world, x, ground + y, z, yaw, pitch)));
        ticks(15);
    }

    void bot(Player player, String order) throws Exception {
        sync(() -> {
            player.sendMessage(Component.text("BOT " + order));
            return null;
        });
    }

    long[] botReport(Player player, String label) throws Exception {
        plugin.report = new CompletableFuture<>();
        bot(player, "report " + label);
        return plugin.report.get(10, TimeUnit.SECONDS);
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

    void player() throws Exception {
        loadAround(0, 100, 220);
        sync(() -> {
            fill(-12, -1, -10, 12, -1, 200, Material.GRAY_CONCRETE);
            placeCar(0, 0);
            return null;
        });
        Player pilot = joined("Tester");
        stand(pilot, -0.5, 0, 3.5, 0, 0);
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

        plugin.fenced = true;
        bot(pilot, helm);
        ticks(10);
        check(plugin.probes > 0 && crafts.crafts().isEmpty() && sync(() -> at(1, 1, 3).getType() == Material.RED_CONCRETE), "a protected car stays put");
        plugin.fenced = false;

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
}
