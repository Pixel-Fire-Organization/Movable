package dev.pixelfire.movable.craft;

import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.joml.Vector3d;

/** Someone aboard, on an invisible seat that moves with the craft. */
final class Rider {
    /** How far below its seat a sitting player's feet are. */
    static final double SEAT_HEIGHT = 0.6;

    final Entity entity;
    final ItemDisplay seat;
    /** Seat position around the pivot with forward along +Z. */
    final Vector3d place;
    /** The block sat on, or -1 when standing. */
    final int cell;
    /** Tick until which another sneak means jumping off. */
    int mayJumpUntil;
    /** The sneak key has been down since the warning. The server asks again every tick while it is. */
    boolean sneakHeld;
    /** Set while the plugin itself takes the rider off. */
    boolean leaving;

    Rider(Entity entity, ItemDisplay seat, Vector3d place, int cell) {
        this.entity = entity;
        this.seat = seat;
        this.place = place;
        this.cell = cell;
    }
}
