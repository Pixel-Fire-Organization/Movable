package dev.pixelfire.movable.event;

import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.event.HandlerList;

/** A moving craft's centre is about to enter another chunk. Cancelling stops it at the edge. */
public final class CraftEnterChunkEvent extends CraftEvent {
    private static final HandlerList HANDLERS = new HandlerList();

    public CraftEnterChunkEvent(UUID craftId, UUID owner, String type, Location location) {
        super(craftId, owner, type, location);
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
