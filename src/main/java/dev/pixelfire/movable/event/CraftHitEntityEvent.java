package dev.pixelfire.movable.event;

import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import org.bukkit.event.HandlerList;

/**
 * A moving craft is about to shove someone out of its way. Cancelling lets the craft pass through them
 * unharmed. Damage is dealt as an attack by the driver, so it can also be cancelled like any other.
 */
public final class CraftHitEntityEvent extends CraftEvent {
    private static final HandlerList HANDLERS = new HandlerList();

    private final LivingEntity entity;
    private double damage;

    public CraftHitEntityEvent(UUID craftId, UUID owner, String type, Location location, LivingEntity entity, double damage) {
        super(craftId, owner, type, location);
        this.entity = entity;
        this.damage = damage;
    }

    /** Who is in the way. */
    public LivingEntity getEntity() {
        return entity;
    }

    /** Damage before armour, or 0 when the craft is slow or hit them a moment ago. */
    public double getDamage() {
        return damage;
    }

    public void setDamage(double damage) {
        this.damage = Math.max(0, damage);
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
