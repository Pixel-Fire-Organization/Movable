package dev.pixelfire.movable.event;

import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;

/** Something is about to happen to a craft. Cancelling stops it. */
public abstract class CraftEvent extends Event implements Cancellable {
    private final UUID craftId;
    private final UUID owner;
    private final String type;
    private final Location location;
    private boolean cancelled;

    protected CraftEvent(UUID craftId, UUID owner, String type, Location location) {
        this.craftId = craftId;
        this.owner = owner;
        this.type = type;
        this.location = location;
    }

    public UUID getCraftId() {
        return craftId;
    }

    /** Player who owns the craft. */
    public UUID getOwner() {
        return owner;
    }

    /** Name of the craft type, such as {@code boat}. */
    public String getCraftType() {
        return type;
    }

    public Location getLocation() {
        return location.clone();
    }

    @Override
    public boolean isCancelled() {
        return cancelled;
    }

    @Override
    public void setCancelled(boolean cancel) {
        cancelled = cancel;
    }
}
