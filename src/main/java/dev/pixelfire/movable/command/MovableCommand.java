package dev.pixelfire.movable.command;

import dev.pixelfire.movable.config.CraftType;
import dev.pixelfire.movable.core.geom.Cells;
import dev.pixelfire.movable.core.store.CraftRecord;
import dev.pixelfire.movable.core.store.CraftRecord.State;
import dev.pixelfire.movable.craft.Craft;
import dev.pixelfire.movable.craft.CraftClicks;
import dev.pixelfire.movable.craft.CraftManager;
import dev.pixelfire.movable.craft.Recovery;
import dev.pixelfire.movable.craft.Refusal;
import dev.pixelfire.movable.interact.HelmSigns;
import dev.pixelfire.movable.storage.CraftStore;
import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.stream.Stream;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Color;
import org.bukkit.OfflinePlayer;
import org.bukkit.Particle;
import org.bukkit.block.Block;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

/** The /movable command. */
public final class MovableCommand implements BasicCommand {
    private static final int LOOK_DISTANCE = 6;
    private static final int OUTLINE_LIMIT = 2000;
    private static final int OUTLINE_REPEATS = 5;
    private static final List<String> EVERYONE = List.of(
        "types", "list", "info", "inspect", "refit", "trust", "untrust", "recall", "dock");
    private static final List<String> ADMIN = List.of("stats", "reload");

    private final JavaPlugin plugin;
    private final CraftManager manager;
    private final CraftStore store;
    private final Recovery recovery;
    private final CraftClicks clicks;
    private final Runnable reload;

    public MovableCommand(JavaPlugin plugin, CraftManager manager, CraftStore store, Recovery recovery, Runnable reload) {
        this.plugin = plugin;
        this.manager = manager;
        this.store = store;
        this.recovery = recovery;
        this.clicks = new CraftClicks(manager);
        this.reload = reload;
    }

    @Override
    public String permission() {
        return "movable.use";
    }

    @Override
    public Collection<String> suggest(CommandSourceStack source, String[] args) {
        CommandSender sender = source.getSender();
        if (args.length <= 1) {
            String typed = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
            return Stream.concat(EVERYONE.stream(),
                    sender.hasPermission("movable.admin") ? ADMIN.stream() : Stream.empty())
                .filter(name -> name.startsWith(typed)).toList();
        }
        if (args.length == 2) {
            String typed = args[1].toLowerCase(Locale.ROOT);
            return switch (args[0].toLowerCase(Locale.ROOT)) {
                case "trust", "untrust" -> plugin.getServer().getOnlinePlayers().stream().map(Player::getName)
                    .filter(name -> name.toLowerCase(Locale.ROOT).startsWith(typed)).toList();
                case "recall" -> sender instanceof Player player
                    ? stowed(player).stream().map(r -> r.name)
                        .filter(name -> name.toLowerCase(Locale.ROOT).startsWith(typed)).toList()
                    : List.of();
                default -> List.of();
            };
        }
        return List.of();
    }

    @Override
    public void execute(CommandSourceStack source, String[] args) {
        CommandSender sender = source.getSender();
        String what = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        String rest = args.length < 2 ? "" : String.join(" ", List.of(args).subList(1, args.length));
        switch (what) {
            case "types" -> types(sender);
            case "stats" -> admin(sender, () -> stats(sender));
            case "reload" -> admin(sender, () -> {
                reload.run();
                manager.messages().send(sender, "reloaded", "count", manager.types().all().size());
            });
            case "list", "info", "inspect", "refit", "trust", "untrust", "recall", "dock" -> {
                if (!(sender instanceof Player player)) {
                    sender.sendPlainMessage("Only players can use /movable " + what + ".");
                    return;
                }
                switch (what) {
                    case "list" -> list(player);
                    case "info" -> info(player);
                    case "inspect" -> inspect(player);
                    case "refit" -> refit(player);
                    case "trust" -> trust(player, rest, true);
                    case "untrust" -> trust(player, rest, false);
                    case "recall" -> recall(player, rest);
                    default -> dock(player);
                }
            }
            default -> sender.sendPlainMessage("/movable <" + String.join(" | ", EVERYONE)
                + (sender.hasPermission("movable.admin") ? " | " + String.join(" | ", ADMIN) : "") + ">");
        }
    }

    private void admin(CommandSender sender, Runnable action) {
        if (sender.hasPermission("movable.admin")) {
            action.run();
        } else {
            manager.messages().send(sender, "no-permission");
        }
    }

    private static Component line(String label, Object value) {
        return Component.text(label + ": ", NamedTextColor.GRAY)
            .append(Component.text(String.valueOf(value), NamedTextColor.WHITE));
    }

    private void types(CommandSender sender) {
        for (CraftType type : manager.types().all()) {
            sender.sendMessage(line(type.id(), type.drive().name().toLowerCase(Locale.ROOT) + ", "
                + type.minBlocks() + "-" + type.maxBlocks() + " blocks, up to "
                + Math.round(type.performance().maxSpeed()) + " blocks/s"));
        }
    }

    private void stats(CommandSender sender) {
        int visible = 0;
        for (Craft craft : manager.crafts()) {
            visible += craft.visibleBlocks();
        }
        sender.sendMessage(line("Known crafts", store.all().size()));
        sender.sendMessage(line("Active crafts", manager.crafts().size()));
        sender.sendMessage(line("Visible blocks", visible));
        sender.sendMessage(line("Jobs waiting", manager.queuedJobs()));
        sender.sendMessage(line("Plugin time per tick", String.format("%.3f ms", manager.averageMillis())));
        sender.sendMessage(line("Server time per tick",
            String.format("%.2f ms", plugin.getServer().getAverageTickTime())));
    }

    private void list(Player player) {
        for (CraftRecord record : store.all()) {
            if (record.owner.equals(player.getUniqueId())) {
                player.sendMessage(line(record.name + " (" + record.type + ")",
                    record.state.name().toLowerCase(Locale.ROOT) + " at " + Recovery.where(record)));
            }
        }
    }

    /** The craft the player is aboard, or the docked one whose helm they look at. */
    private CraftRecord target(Player player) {
        Craft aboard = manager.carrying(player);
        if (aboard != null) {
            return aboard.record();
        }
        Block block = player.getTargetBlockExact(LOOK_DISTANCE);
        CraftRecord record = block == null ? null : store.byHelm(block);
        if (record == null) {
            manager.messages().send(player, "no-craft");
        }
        return record;
    }

    private CraftRecord ownTarget(Player player) {
        CraftRecord record = target(player);
        if (record != null && !record.owner.equals(player.getUniqueId())
            && !player.hasPermission("movable.bypass.owner")) {
            manager.messages().send(player, "not-yours", "owner", record.ownerName);
            return null;
        }
        return record;
    }

    private void info(Player player) {
        CraftRecord record = target(player);
        if (record == null) {
            return;
        }
        player.sendMessage(line("Name", record.name));
        player.sendMessage(line("Type", record.type));
        player.sendMessage(line("Owner", record.ownerName));
        player.sendMessage(line("Blocks", record.cells.length));
        player.sendMessage(line("Fuel", Math.round(record.fuel) + " s"));
        List<String> trusted = record.trusted.stream()
            .map(id -> plugin.getServer().getOfflinePlayer(id).getName()).filter(Objects::nonNull).toList();
        if (!trusted.isEmpty()) {
            player.sendMessage(line("Shared with", String.join(", ", trusted)));
        }
    }

    private void withHelm(Player player, HelmAction action) {
        Block block = player.getTargetBlockExact(LOOK_DISTANCE);
        HelmSigns.Helm helm = block == null ? null : HelmSigns.read(manager, block);
        if (helm == null) {
            manager.messages().send(player, "no-craft");
        } else if (helm.type() == null) {
            manager.messages().send(player, "unknown-type", "type", helm.typeName());
        } else {
            action.run(block, helm);
        }
    }

    @FunctionalInterface
    private interface HelmAction {
        void run(Block block, HelmSigns.Helm helm);
    }

    private void inspect(Player player) {
        withHelm(player, (block, helm) -> manager.inspect(block, helm.type(), player, result -> {
            if (result instanceof Refusal refusal) {
                manager.messages().send(player, refusal.key(), refusal.values());
            } else if (result instanceof long[] cells) {
                manager.messages().send(player, "inspected", "count", cells.length);
                for (int i = 0; i < OUTLINE_REPEATS; i++) {
                    plugin.getServer().getScheduler().runTaskLater(plugin, () -> outline(player, block, cells), i * 10L);
                }
            }
        }));
    }

    private static void outline(Player player, Block helm, long[] cells) {
        if (!player.getWorld().equals(helm.getWorld())) {
            return;
        }
        Particle.DustOptions dust = new Particle.DustOptions(Color.AQUA, 1);
        int skip = Math.max(1, cells.length / OUTLINE_LIMIT);
        for (int i = 0; i < cells.length; i += skip) {
            player.spawnParticle(Particle.DUST, helm.getX() + Cells.x(cells[i]) + 0.5,
                helm.getY() + Cells.y(cells[i]) + 1.02, helm.getZ() + Cells.z(cells[i]) + 0.5, 1, 0, 0, 0, 0, dust, true);
        }
    }

    private void refit(Player player) {
        withHelm(player, (block, helm) -> {
            CraftRecord record = store.byHelm(block);
            if (record == null) {
                manager.messages().send(player, "no-craft");
            } else if (!record.owner.equals(player.getUniqueId()) && !player.hasPermission("movable.bypass.owner")) {
                manager.messages().send(player, "not-yours", "owner", record.ownerName);
            } else {
                manager.refit(block, helm.type(), player, result -> {
                    if (result instanceof Refusal refusal) {
                        manager.messages().send(player, refusal.key(), refusal.values());
                    } else {
                        manager.messages().send(player, "refitted", "count", result);
                    }
                });
            }
        });
    }

    private void trust(Player player, String name, boolean add) {
        CraftRecord record = ownTarget(player);
        if (record == null) {
            return;
        }
        OfflinePlayer other = plugin.getServer().getPlayerExact(name);
        if (other == null && !name.isEmpty()) {
            other = plugin.getServer().getOfflinePlayerIfCached(name);
        }
        if (other == null) {
            manager.messages().send(player, "unknown-player", "player", name);
            return;
        }
        if (add) {
            record.trusted.add(other.getUniqueId());
        } else {
            record.trusted.remove(other.getUniqueId());
        }
        store.save(record);
        manager.messages().send(player, add ? "trusted" : "untrusted", "player", name, "name", record.name);
    }

    private List<CraftRecord> stowed(Player player) {
        List<CraftRecord> out = new ArrayList<>();
        for (CraftRecord record : store.all()) {
            if (record.state == State.STOWED && record.owner.equals(player.getUniqueId())) {
                out.add(record);
            }
        }
        return out;
    }

    private void recall(Player player, String name) {
        CraftRecord record = stowed(player).stream()
            .filter(r -> name.isEmpty() || r.name.equalsIgnoreCase(name)).findFirst().orElse(null);
        if (record == null) {
            manager.messages().send(player, "nothing-stowed");
            return;
        }
        recovery.recall(record, player, refusal -> {
            if (refusal == null) {
                manager.messages().send(player, "recalled", "name", record.name, "where", Recovery.where(record));
            } else {
                manager.messages().send(player, refusal.key(), refusal.values());
            }
        });
    }

    private void dock(Player player) {
        Craft craft = manager.carrying(player);
        if (craft == null) {
            manager.messages().send(player, "no-craft");
        } else if (!craft.mayUse(player)) {
            manager.messages().send(player, "not-yours", "owner", craft.record().ownerName);
        } else if (craft.speed() > 2) {
            manager.messages().actionBar(player, "slow-down");
        } else {
            clicks.requestDock(craft, player);
        }
    }
}
