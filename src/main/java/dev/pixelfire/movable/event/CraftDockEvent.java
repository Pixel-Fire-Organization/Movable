package dev.pixelfire.movable.event;

import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.event.HandlerList;

/** A craft is about to be placed in the world. The location is where its helm will be. */
public final class CraftDockEvent extends CraftEvent {
    private static final HandlerList HANDLERS = new HandlerList();

    public CraftDockEvent(UUID craftId, UUID owner, String type, Location location) {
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
