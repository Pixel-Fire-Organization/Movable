package dev.pixelfire.movable.event;

import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.block.BlockBreakEvent;

/**
 * Asks other plugins whether a player may build at a block. Nothing is broken. Plugins that log or reward
 * breaking blocks should ignore this subclass.
 */
public final class ProtectionProbeEvent extends BlockBreakEvent {
    public ProtectionProbeEvent(Block block, Player player) {
        super(block, player);
        setDropItems(false);
        setExpToDrop(0);
    }
}
