package dev.pixelfire.movable.craft;

import dev.pixelfire.movable.config.Settings;
import dev.pixelfire.movable.core.motion.Motion;
import dev.pixelfire.movable.event.CraftHitEntityEvent;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;

/** Players and mobs in the way of crafts: shoved aside, hurt at speed, and never left inside blocks. */
final class Bystanders {
    /** Blocks per tick below which a craft does not count as moving. */
    private static final double CREEP = 0.02;
    /** Distance between the points of its path a craft is checked at, less than anyone is wide. */
    private static final double STEP = 0.5;
    private static final int HURT_AGAIN_TICKS = 20;
    private static final int GRACE_TICKS = 40;
    private static final int RUN_OVER_TICKS = 100;
    private static final int HEADROOM = 8;

    /** Who ran someone over, for telling the others how they died. */
    record RunOver(String driver, String craft, int tick) {
    }

    private final Map<UUID, Integer> hurtAt = new HashMap<>();
    private final Map<UUID, Integer> safeUntil = new HashMap<>();
    private final Map<UUID, RunOver> runOver = new HashMap<>();
    private Settings settings;

    void configure(Settings settings) {
        this.settings = settings;
    }

    /** Someone has just got off. The craft they were on may still be all around them. */
    void gotOff(Entity entity, int tick) {
        safeUntil.put(entity.getUniqueId(), tick + GRACE_TICKS);
    }

    /** The craft that hurt this player a moment ago, or null. */
    RunOver runOver(Player player, int tick) {
        RunOver last = runOver.get(player.getUniqueId());
        return last != null && tick - last.tick <= RUN_OVER_TICKS ? last : null;
    }

    void forgetOld(int tick) {
        hurtAt.values().removeIf(at -> tick - at > HURT_AGAIN_TICKS);
        safeUntil.values().removeIf(until -> tick > until);
        runOver.values().removeIf(last -> tick - last.tick > RUN_OVER_TICKS);
    }

    /**
     * Shoves everyone the craft ran into since its last pose.
     *
     * @param driver who answers for it, or null
     * @param aboard says who is riding a craft
     */
    void shove(Craft craft, double lastX, double lastY, double lastZ, float lastHeading, Player driver,
               Predicate<Entity> aboard, int tick) {
        Motion m = craft.motion;
        double dx = m.x - lastX;
        double dy = m.y - lastY;
        double dz = m.z - lastZ;
        double turn = Math.toRadians(m.heading - lastHeading);
        turn = Math.atan2(Math.sin(turn), Math.cos(turn));
        double reach = craft.radius();
        if (!settings.push() || Math.sqrt(dx * dx + dy * dy + dz * dz) + Math.abs(turn) * reach < CREEP) {
            return;
        }
        BoundingBox box = new BoundingBox(m.x - reach, m.y, m.z - reach, m.x + reach, m.y + craft.hull.height(), m.z + reach)
            .expandDirectional(-dx, -dy, -dz);
        Collection<Entity> near = craft.world.getNearbyEntities(box, e -> e instanceof LivingEntity && !e.isDead()
            && !(e instanceof ArmorStand stand && stand.isMarker())
            && !(e instanceof Player p && p.getGameMode() == GameMode.SPECTATOR));
        for (Entity entity : near) {
            if (aboard.test(entity) || safeUntil.getOrDefault(entity.getUniqueId(), 0) >= tick) {
                continue;
            }
            // How the part of the craft next to them moved: the end of a turning ship moves though its middle does not.
            double rx = entity.getX() - m.x;
            double rz = entity.getZ() - m.z;
            double vx = dx + rx - (rx * Math.cos(turn) + rz * Math.sin(turn));
            double vz = dz + rz - (rz * Math.cos(turn) - rx * Math.sin(turn));
            if (touches(craft, entity.getBoundingBox(), vx, dy, vz)) {
                hit(craft, (LivingEntity) entity, new Vector(vx, dy, vz), rx, rz, driver, tick);
            }
        }
    }

    /** Whether any block of the craft passed through this box on the way to where it is now. */
    private static boolean touches(Craft craft, BoundingBox box, double vx, double vy, double vz) {
        int steps = Math.max(1, (int) Math.ceil(Math.sqrt(vx * vx + vy * vy + vz * vz) / STEP));
        int levels = Math.max(1, (int) Math.ceil(box.getHeight() / STEP));
        for (int step = 0; step < steps; step++) {
            double back = (double) step / steps;
            for (int level = 0; level <= levels; level++) {
                double y = box.getMinY() + 0.05 + (box.getHeight() - 0.1) * level / levels + vy * back;
                for (int corner = 0; corner < 5; corner++) {
                    double x = corner == 4 ? box.getCenterX() : (corner & 1) == 0 ? box.getMinX() : box.getMaxX();
                    double z = corner == 4 ? box.getCenterZ() : (corner & 2) == 0 ? box.getMinZ() : box.getMaxZ();
                    if (craft.occupies(x + vx * back, y, z + vz * back)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private void hit(Craft craft, LivingEntity entity, Vector velocity, double rx, double rz, Player driver, int tick) {
        double speed = velocity.length() * 20;
        boolean again = tick - hurtAt.getOrDefault(entity.getUniqueId(), -HURT_AGAIN_TICKS) < HURT_AGAIN_TICKS;
        // Without a driver nobody answers for hurting a player, and PvP rules could not be applied.
        double damage = again || driver == null && entity instanceof Player ? 0
            : Math.max(0, speed - settings.hurtAbove()) * settings.damagePerSpeed();
        CraftHitEntityEvent event = new CraftHitEntityEvent(
            craft.record.id, craft.record.owner, craft.type.id(), entity.getLocation(), entity, damage);
        if (!event.callEvent()) {
            return;
        }
        if (event.getDamage() > 0) {
            hurtAt.put(entity.getUniqueId(), tick);
            if (entity instanceof Player player && driver != null) {
                runOver.put(player.getUniqueId(), new RunOver(driver.getName(), craft.record.name, tick));
            }
            DamageSource.Builder source = DamageSource.builder(driver == null ? DamageType.MOB_ATTACK : DamageType.PLAYER_ATTACK);
            if (driver != null) {
                source.withCausingEntity(driver).withDirectEntity(driver);
            }
            entity.damage(event.getDamage(), source.build());
        }
        // After the damage, which has a knockback of its own.
        Entity moved = entity;
        while (moved.getVehicle() != null) {
            moved = moved.getVehicle();
        }
        moved.setVelocity(push(entity, velocity, rx, rz));
    }

    /** Along with the craft, a little faster than it goes, and out to the nearer side. */
    private static Vector push(Entity entity, Vector velocity, double rx, double rz) {
        double level = Math.hypot(velocity.getX(), velocity.getZ());
        double sideX;
        double sideZ;
        if (level < CREEP) {
            // Rising or landing: straight out from the middle.
            double away = Math.hypot(rx, rz);
            sideX = away < 0.1 ? 1 : rx / away;
            sideZ = away < 0.1 ? 0 : rz / away;
        } else {
            sideX = -velocity.getZ() / level;
            sideZ = velocity.getX() / level;
            double side = rx * sideX + rz * sideZ;
            if (Math.abs(side) < 0.1 ? (entity.getEntityId() & 1) == 0 : side < 0) {
                sideX = -sideX;
                sideZ = -sideZ;
            }
        }
        double along = level < CREEP ? 0 : Math.min(level * 1.15 + 0.1, 2.5) / level;
        double aside = 0.35 + Math.min(level, 1) * 0.15;
        return new Vector(velocity.getX() * along + sideX * aside,
            Math.max(0.2, velocity.getY() + 0.1) + Math.min(level, 1) * 0.15,
            velocity.getZ() * along + sideZ * aside);
    }

    /** Lifts anyone out of the blocks of a craft that has just docked on them. */
    static void free(Craft craft) {
        Motion m = craft.motion;
        double reach = craft.radius();
        BoundingBox box = new BoundingBox(m.x - reach, m.y, m.z - reach, m.x + reach, m.y + craft.hull.height(), m.z + reach);
        for (Entity entity : craft.world.getNearbyEntities(box, e -> e instanceof LivingEntity && !e.isInsideVehicle())) {
            Location feet = entity.getLocation();
            if (!touches(craft, entity.getBoundingBox(), 0, 0, 0) || open(feet, entity.getHeight())) {
                continue;
            }
            for (int up = 0; up < craft.hull.height() + HEADROOM && !open(feet, entity.getHeight()); up++) {
                feet.setY(Math.floor(feet.getY()) + 1);
            }
            entity.teleport(feet);
        }
    }

    private static boolean open(Location feet, double height) {
        for (double above = 0.1; above < height + 0.9; above += 1) {
            if (!feet.clone().add(0, Math.min(above, height - 0.1), 0).getBlock().isPassable()) {
                return false;
            }
        }
        return true;
    }
}
