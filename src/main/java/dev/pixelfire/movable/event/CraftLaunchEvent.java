package dev.pixelfire.movable.event;

import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.event.HandlerList;

/** A craft is about to be lifted out of the world. The location is its helm. */
public final class CraftLaunchEvent extends CraftEvent {
    private static final HandlerList HANDLERS = new HandlerList();

    public CraftLaunchEvent(UUID craftId, UUID owner, String type, Location location) {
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
