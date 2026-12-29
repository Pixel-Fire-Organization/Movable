package dev.pixelfire.movable.world;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import org.bukkit.Bukkit;
import org.bukkit.entity.Entity;

/**
 * Sets an entity's position without a teleport.
 *
 * <p>This is the plugin's only use of server internals. {@link Entity#teleport} fires a teleport event for
 * every rider and sends them their position and view direction again, which at twenty times a second takes
 * the camera away from the player. Setting the position lets the server's ordinary movement tracking tell
 * clients about it.
 */
public final class EntityMover {
    private final MethodHandle getHandle;
    private final MethodHandle setPosition;

    /** @throws ReflectiveOperationException when this server does not have the expected methods */
    public EntityMover() throws ReflectiveOperationException {
        MethodHandles.Lookup lookup = MethodHandles.publicLookup();
        ClassLoader server = Bukkit.getServer().getClass().getClassLoader();
        Class<?> craftEntity = Class.forName("org.bukkit.craftbukkit.entity.CraftEntity", true, server);
        Class<?> entity = Class.forName("net.minecraft.world.entity.Entity", true, server);
        getHandle = lookup.findVirtual(craftEntity, "getHandle", MethodType.methodType(entity))
            .asType(MethodType.methodType(Object.class, Entity.class));
        setPosition = lookup.findVirtual(entity, "setPos",
                MethodType.methodType(void.class, double.class, double.class, double.class))
            .asType(MethodType.methodType(void.class, Object.class, double.class, double.class, double.class));
    }

    public void move(Entity entity, double x, double y, double z) {
        try {
            setPosition.invokeExact((Object) getHandle.invokeExact(entity), x, y, z);
        } catch (RuntimeException | Error e) {
            throw e;
        } catch (Throwable e) {
            throw new IllegalStateException(e);
        }
    }
}
