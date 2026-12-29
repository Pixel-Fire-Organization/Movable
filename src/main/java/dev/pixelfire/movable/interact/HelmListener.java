package dev.pixelfire.movable.interact;

import dev.pixelfire.movable.config.CraftType;
import dev.pixelfire.movable.core.store.CraftRecord;
import dev.pixelfire.movable.craft.Craft;
import dev.pixelfire.movable.craft.CraftManager;
import dev.pixelfire.movable.craft.Refusal;
import dev.pixelfire.movable.storage.CraftStore;
import net.kyori.adventure.text.Component;
import org.bukkit.block.Block;
import org.bukkit.block.sign.Side;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.SignChangeEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;

/** Docked crafts: writing helms and launching from them. */
public final class HelmListener implements Listener {
    private final CraftManager manager;
    private final CraftStore store;

    public HelmListener(CraftManager manager, CraftStore store) {
        this.manager = manager;
        this.store = store;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSign(SignChangeEvent event) {
        if (event.getSide() != Side.FRONT || !HelmSigns.plain(event.line(0)).equalsIgnoreCase(HelmSigns.TAG)) {
            return;
        }
        Player player = event.getPlayer();
        String typeName = HelmSigns.plain(event.line(1));
        CraftType type = manager.types().get(typeName);
        if (type == null) {
            manager.messages().send(player, "unknown-type", "type", typeName);
            event.setCancelled(true);
            return;
        }
        if (!HelmSigns.mayLaunch(player, type)) {
            manager.messages().send(player, "no-permission");
            event.setCancelled(true);
            return;
        }
        event.line(0, HelmSigns.title());
        event.line(1, Component.text(type.id()));
        manager.messages().send(player, "sign-ready", "type", type.id());
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onUse(PlayerInteractEvent event) {
        Block block = event.getClickedBlock();
        if (block == null || event.useInteractedBlock() == Event.Result.DENY) {
            return;
        }
        if (manager.isLocked(block)) {
            event.setCancelled(true);
            return;
        }
        Player player = event.getPlayer();
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || player.isSneaking()) {
            return;
        }
        HelmSigns.Helm helm = HelmSigns.read(manager, block);
        if (helm == null) {
            return;
        }
        event.setCancelled(true);
        if (event.getHand() == EquipmentSlot.HAND) {
            launch(player, block, helm);
        }
    }

    private void launch(Player player, Block block, HelmSigns.Helm helm) {
        if (helm.type() == null) {
            manager.messages().send(player, "unknown-type", "type", helm.typeName());
            return;
        }
        if (!HelmSigns.mayLaunch(player, helm.type())) {
            manager.messages().send(player, "no-permission");
            return;
        }
        CraftRecord known = store.byHelm(block);
        if (known != null && !mayUse(player, known)) {
            manager.messages().send(player, "not-yours", "owner", known.ownerName);
            return;
        }
        manager.launch(block, helm.type(), helm.name(), player, result -> {
            if (result instanceof Refusal refusal) {
                manager.messages().send(player, refusal.key(), refusal.values());
            } else if (result instanceof Craft craft) {
                manager.messages().send(player, "launched", "name", craft.record().name);
            }
        });
    }

    static boolean mayUse(Player player, CraftRecord record) {
        return record.owner.equals(player.getUniqueId()) || record.trusted.contains(player.getUniqueId())
            || player.hasPermission("movable.bypass.owner");
    }

    /** Building onto a docked craft does not add to it by itself, so say how. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBuild(BlockPlaceEvent event) {
        Block against = event.getBlockAgainst();
        CraftRecord record = store.covering(
            against.getWorld().getUID(), against.getX(), against.getY(), against.getZ());
        if (record != null && mayUse(event.getPlayer(), record)) {
            manager.messages().actionBar(event.getPlayer(), "refit-hint", "name", record.name);
        }
    }
}
