package dev.pixelfire.movable.craft;

import dev.pixelfire.movable.config.Settings.CargoAccess;
import dev.pixelfire.movable.core.geom.Cells;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.block.data.Bisected;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Lightable;
import org.bukkit.block.data.Openable;
import org.bukkit.block.data.type.Door;
import org.bukkit.block.data.type.Switch;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.joml.Vector3d;

/** What happens when a player clicks a block of an active craft. */
public final class CraftClicks {
    private static final double REACH = 5;
    private static final double SLOW = 2;

    private final CraftManager manager;

    public CraftClicks(CraftManager manager) {
        this.manager = manager;
    }

    public void click(Craft craft, Player player) {
        if (craft.phase != Craft.Phase.ACTIVE) {
            return;
        }
        Location eye = player.getEyeLocation();
        Rider rider = craft.rider(player);
        if (rider != null) {
            // The server moves riders after the craft, so at speed their own position is behind by a block.
            Vector3d seat = craft.toWorld(rider.place);
            eye.set(seat.x, seat.y - Rider.SEAT_HEIGHT + player.getEyeHeight(), seat.z);
        }
        int cell = craft.lookedAt(eye, REACH, rider == null ? -1 : rider.cell);
        if (cell < 0) {
            return;
        }
        BlockData data = craft.blocks.data[cell];
        Material material = data.getMaterial();
        if (cell == 0) {
            helm(craft, player);
        } else if (craft.cargo.isHold(cell)) {
            cargo(craft, player, cell);
        } else if (manager.isSeat(craft, cell)) {
            manager.sit(craft, player, cell);
        } else if (material == Material.BELL || material == Material.NOTE_BLOCK) {
            sound(craft, cell, material == Material.BELL ? Sound.BLOCK_BELL_USE : Sound.BLOCK_NOTE_BLOCK_DIDGERIDOO, 3);
        } else if (data instanceof Openable && !material.name().startsWith("IRON_")) {
            open(craft, cell);
        } else if (data instanceof Switch) {
            boolean lit = false;
            for (int i = 0; i < craft.blocks.data.length; i++) {
                lit |= isLamp(craft, i) && ((Lightable) craft.blocks.data[i]).isLit();
            }
            for (int i = 0; i < craft.blocks.data.length; i++) {
                if (isLamp(craft, i)) {
                    light(craft, i, !lit);
                }
            }
            sound(craft, cell, Sound.BLOCK_LEVER_CLICK, 1);
        } else if (isLamp(craft, cell)) {
            light(craft, cell, !((Lightable) data).isLit());
            sound(craft, cell, Sound.BLOCK_LEVER_CLICK, 1);
        }
    }

    public void closed(Inventory inventory) {
        if (inventory.getHolder(false) instanceof Cargo.Hold hold) {
            manager.cargoClosed(hold.craft);
        }
    }

    private void helm(Craft craft, Player player) {
        if (!craft.mayUse(player)) {
            manager.messages().send(player, "not-yours", "owner", craft.record.ownerName);
        } else if (manager.refuel(craft, player)) {
            return;
        } else if (!player.getUniqueId().equals(craft.pilot)) {
            if (craft.pilot == null) {
                manager.takeControls(craft, player);
            }
        } else if (craft.speed() > SLOW) {
            manager.messages().actionBar(player, "slow-down");
        } else {
            requestDock(craft, player);
        }
    }

    public void requestDock(Craft craft, Player player) {
        manager.dock(craft, player, refusal -> {
            if (refusal == null) {
                manager.messages().send(player, "docked", "name", craft.record.name);
            } else {
                manager.messages().send(player, refusal.key(), refusal.values());
            }
        });
    }

    private void cargo(Craft craft, Player player, int cell) {
        CargoAccess access = manager.settings().cargoAccess();
        boolean allowed = craft.mayUse(player) || access == CargoAccess.EVERYONE
            || access == CargoAccess.RIDERS && craft.rider(player) != null;
        if (!allowed) {
            manager.messages().send(player, "not-yours", "owner", craft.record.ownerName);
            return;
        }
        Cargo.Hold hold = craft.cargo.hold(cell);
        if (hold == null) {
            manager.messages().actionBar(player, "sealed");
            return;
        }
        player.openInventory(hold.getInventory());
        sound(craft, cell, Sound.BLOCK_CHEST_OPEN, 0.5f);
    }

    private void open(Craft craft, int cell) {
        Openable openable = (Openable) craft.blocks.data[cell];
        boolean opened = !openable.isOpen();
        openable.setOpen(opened);
        craft.view.refresh(cell);
        if (openable instanceof Door door) {
            long at = craft.blocks.cells[cell];
            int other = craft.hull.indexOf(Cells.x(at),
                Cells.y(at) + (door.getHalf() == Bisected.Half.BOTTOM ? 1 : -1), Cells.z(at));
            if (other >= 0 && craft.blocks.data[other] instanceof Door half) {
                half.setOpen(opened);
                craft.view.refresh(other);
            }
        }
        sound(craft, cell, opened ? Sound.BLOCK_WOODEN_DOOR_OPEN : Sound.BLOCK_WOODEN_DOOR_CLOSE, 1);
    }

    private static boolean isLamp(Craft craft, int cell) {
        Material material = craft.blocks.data[cell].getMaterial();
        return material == Material.REDSTONE_LAMP || material.name().endsWith("COPPER_BULB");
    }

    private static void light(Craft craft, int cell, boolean lit) {
        ((Lightable) craft.blocks.data[cell]).setLit(lit);
        craft.view.refresh(cell);
    }

    private static void sound(Craft craft, int cell, Sound sound, float volume) {
        long at = craft.blocks.cells[cell];
        Vector3d where = craft.toWorld(craft.placeOf(Cells.x(at) + 0.5, Cells.y(at) + 0.5, Cells.z(at) + 0.5));
        craft.world.playSound(new Location(craft.world, where.x, where.y, where.z), sound,
            SoundCategory.BLOCKS, volume, 1);
    }
}
