package dev.pixelfire.movable.selftest;

import dev.pixelfire.movable.MovablePlugin;
import dev.pixelfire.movable.event.CraftDockEvent;
import dev.pixelfire.movable.event.CraftHitEntityEvent;
import dev.pixelfire.movable.event.CraftLaunchEvent;
import dev.pixelfire.movable.event.ProtectionProbeEvent;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.entity.SpawnCategory;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Drives real crafts on a real server and stops it with the result. The system property
 * {@code movable.selftest} picks what to run: {@code integration}, {@code e2e} (needs tools/testbot),
 * {@code performance}, {@code crash} (halts the server with a craft in the air) or {@code recover} (run
 * after {@code crash}). tools/test.sh runs them and judges the log.
 */
public final class SelfTestPlugin extends JavaPlugin implements Listener {
    MovablePlugin movable;
    volatile int failures;
    /** Refuse launches and docks, as another plugin might. */
    volatile boolean veto;
    /** Refuse building, as a protection plugin would. */
    volatile boolean fenced;
    volatile int probes;
    /** Keep crafts from touching anyone, as another plugin might. */
    volatile boolean untouchable;
    /** What was last said about a player's death. */
    volatile String lastDeath = "";
    volatile CompletableFuture<long[]> report;

    @Override
    public void onEnable() {
        String mode = System.getProperty("movable.selftest", "");
        if (mode.isEmpty()) {
            return;
        }
        getLogger().info("SELFTEST starting " + mode);
        movable = getPlugin(MovablePlugin.class);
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

    @EventHandler
    public void onHit(CraftHitEntityEvent event) {
        event.setCancelled(untouchable);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(PlayerDeathEvent event) {
        lastDeath = event.deathMessage() == null ? ""
            : PlainTextComponentSerializer.plainText().serialize(event.deathMessage());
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
            onMain(() -> {
                // Animals would cost time and traffic of their own.
                for (SpawnCategory category : SpawnCategory.values()) {
                    if (category != SpawnCategory.MISC) {
                        Bukkit.getWorlds().getFirst().setSpawnLimit(category, 0);
                    }
                }
            });
            if (!List.of("performance", "e2e", "multiplayer").contains(mode)) {
                // No need to wait for real time when nothing is being measured.
                onMain(() -> Bukkit.getServerTickManager().requestGameToSprint(10_000_000));
            }
            switch (mode) {
                case "integration" -> {
                    Vehicles vehicles = new Vehicles(this);
                    scenario("land", vehicles::car);
                    scenario("water", vehicles::boat);
                    scenario("under water", vehicles::submarine);
                    scenario("rails", vehicles::train);
                    scenario("refusals and helicopter", vehicles::refusals);
                    scenario("no room to dock", vehicles::rebuildAndStow);
                    scenario("plane", vehicles::plane);
                    new Traffic(this).run();
                    new EdgeCases(this).run();
                    new InTheWay(this).run();
                    new Chunks(this).run();
                }
                case "crash" -> new Crash(this).crash();
                case "recover" -> new Crash(this).recover();
                case "e2e" -> scenario("one player from sign to quitting", new Players(this)::player);
                case "multiplayer" -> new Multiplayer(this).run();
                case "performance" -> new Performance(this).performance();
                default -> throw new IllegalArgumentException(mode);
            }
        } catch (Throwable e) {
            broken(mode, e);
        }
        getLogger().info("SELFTEST " + (failures == 0 ? "PASSED " : "FAILED ") + mode);
        Bukkit.getScheduler().runTask(this, Bukkit::shutdown);
    }

    private void onMain(Runnable work) throws Exception {
        Bukkit.getScheduler().callSyncMethod(this, () -> {
            work.run();
            return null;
        }).get();
    }

    @FunctionalInterface
    interface Scenario {
        void run() throws Exception;
    }

    /** One that breaks is reported and does not stop the ones after it. */
    void scenario(String name, Scenario scenario) {
        if (!name.contains(System.getProperty("movable.selftest.only", ""))) {
            return;
        }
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
}
