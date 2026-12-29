package dev.pixelfire.movable;

import dev.pixelfire.movable.command.MovableCommand;
import dev.pixelfire.movable.config.CraftTypes;
import dev.pixelfire.movable.config.Messages;
import dev.pixelfire.movable.config.Settings;
import dev.pixelfire.movable.craft.CraftManager;
import dev.pixelfire.movable.craft.Recovery;
import dev.pixelfire.movable.interact.AboardListener;
import dev.pixelfire.movable.interact.DockedBlocksListener;
import dev.pixelfire.movable.interact.HelmListener;
import dev.pixelfire.movable.storage.CraftStore;
import dev.pixelfire.movable.world.EntityMover;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.logging.Level;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.Listener;
import org.bukkit.plugin.java.JavaPlugin;

/** Turns block builds into vehicles. See docs/SPEC.md. */
public final class MovablePlugin extends JavaPlugin {
    private static final List<String> TYPES = List.of(
        "airship", "boat", "car", "helicopter", "plane", "ship", "submarine", "train", "truck");

    private CraftStore store;
    private CraftManager manager;
    private Recovery recovery;

    @Override
    public void onEnable() {
        EntityMover mover;
        try {
            mover = new EntityMover();
        } catch (ReflectiveOperationException e) {
            getLogger().log(Level.SEVERE, "This server version is not supported: entities cannot be moved", e);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        CraftStore opened = new CraftStore(getDataPath().resolve("crafts"), getLogger());
        try {
            opened.load();
        } catch (IOException e) {
            getLogger().log(Level.SEVERE, "Saved crafts cannot be read, so nothing will run", e);
            opened.close();
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        store = opened;
        manager = new CraftManager(this, store, mover);
        writeDefaults();
        configure();
        recovery = new Recovery(manager, getLogger());

        for (Listener listener : List.of(new HelmListener(manager, store),
            new DockedBlocksListener(manager, store), new AboardListener(manager))) {
            getServer().getPluginManager().registerEvents(listener, this);
        }
        MovableCommand command = new MovableCommand(this, manager, store, recovery, this::configure);
        getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event ->
            event.registrar().register("movable", "Vehicles built from blocks", List.of("mov"), command));

        getServer().getScheduler().runTaskTimer(this, manager::tick, 1, 1);
        getServer().getScheduler().runTaskTimer(this, this::dropOldPayloads, 1200, 1200);
        // Once worlds are up.
        getServer().getScheduler().runTask(this, () -> {
            manager.warmUp();
            recovery.afterStart();
        });
    }

    @Override
    public void onDisable() {
        if (store == null) {
            return;
        }
        manager.dockAll();
        store.close();
    }

    public CraftManager manager() {
        return manager;
    }

    public CraftStore store() {
        return store;
    }

    public Recovery recovery() {
        return recovery;
    }

    private void writeDefaults() {
        saveDefaultConfig();
        if (!new File(getDataFolder(), "messages.yml").exists()) {
            saveResource("messages.yml", false);
        }
        // Only for a fresh install, so that types an administrator deleted stay deleted.
        if (!new File(getDataFolder(), "types").exists()) {
            for (String type : TYPES) {
                saveResource("types/" + type + ".yml", false);
            }
        }
    }

    private void configure() {
        reloadConfig();
        YamlConfiguration messages = YamlConfiguration.loadConfiguration(new File(getDataFolder(), "messages.yml"));
        try (var in = new java.io.InputStreamReader(getResource("messages.yml"), java.nio.charset.StandardCharsets.UTF_8)) {
            messages.setDefaults(YamlConfiguration.loadConfiguration(in));
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        manager.configure(
            Settings.read(getConfig(), getLogger()::warning),
            CraftTypes.load(new File(getDataFolder(), "types"), getLogger()::warning),
            new Messages(messages));
    }

    private void dropOldPayloads() {
        store.dropPayloadsBefore(System.currentTimeMillis() - manager.keepMillis());
    }
}
