package dev.pixelfire.movable.craft;

import dev.pixelfire.movable.config.CraftType;
import dev.pixelfire.movable.config.CraftTypes;
import dev.pixelfire.movable.config.Messages;
import dev.pixelfire.movable.config.Settings;
import dev.pixelfire.movable.core.geom.Cells;
import dev.pixelfire.movable.core.geom.Heading;
import dev.pixelfire.movable.core.motion.Controls;
import dev.pixelfire.movable.core.motion.Motion;
import dev.pixelfire.movable.core.motion.Motion.Obstacle;
import dev.pixelfire.movable.core.motion.Performance.Throttle;
import dev.pixelfire.movable.core.store.CraftRecord;
import dev.pixelfire.movable.core.store.CraftRecord.Site;
import dev.pixelfire.movable.core.store.CraftRecord.State;
import dev.pixelfire.movable.event.CraftEnterChunkEvent;
import dev.pixelfire.movable.storage.BlockEntities;
import dev.pixelfire.movable.storage.CraftStore;
import dev.pixelfire.movable.world.BlockTable;
import dev.pixelfire.movable.world.EntityMover;
import dev.pixelfire.movable.world.WorldTerrain;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import org.bukkit.Input;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.BoundingBox;
import org.joml.Vector3d;

/** Every craft that is out of the world, and the once-a-tick work of moving them. Main thread only. */
public final class CraftManager {
    private static final int SMALL = 250;
    private static final int MEDIUM = 800;
    private static final int LOAD_CHECK_TICKS = 100;
    private static final int HUD_TICKS = 4;
    private static final int FUEL_SEARCH_TICKS = 60;
    private static final double SLOW = 2.0;
    private static final int LOOK_AHEAD_EVERY = 10;
    private static final int LOOK_AHEAD_TICKS = 60;
    private static final int CHUNK = 16;

    private record Lock(Craft craft, UUID world, LongOpenHashSet cells) {
    }

    private record Ticket(UUID world, long chunk) {
    }

    private final JavaPlugin plugin;
    private final CraftStore store;
    private final EntityMover mover;
    private final BlockData air = Material.AIR.createBlockData();
    private final BlockData water = Material.WATER.createBlockData();
    private final Map<UUID, Craft> crafts = new HashMap<>();
    private final Map<Entity, Craft> bySeat = new HashMap<>();
    private final Map<Entity, Craft> byClickBox = new HashMap<>();
    private final Map<UUID, WorldTerrain> terrains = new HashMap<>();
    private final Map<Ticket, Integer> tickets = new HashMap<>();
    private final Map<Job, Lock> locks = new IdentityHashMap<>();
    private final Map<UUID, Integer> launching = new HashMap<>();
    private final WorkQueue work;
    private final Bystanders bystanders = new Bystanders();
    private Settings settings;
    private CraftTypes types;
    private Messages messages;
    private BlockTable table;
    private Hud hud;
    private int tick;
    private boolean shedding;
    private long lastTickNanos;
    private double averageNanos;

    public CraftManager(JavaPlugin plugin, CraftStore store, EntityMover mover) {
        this.plugin = plugin;
        this.store = store;
        this.mover = mover;
        this.work = new WorkQueue(plugin.getLogger());
    }

    public void configure(Settings settings, CraftTypes types, Messages messages) {
        this.settings = settings;
        this.types = types;
        this.messages = messages;
        this.table = new BlockTable(settings.notCraft());
        this.hud = new Hud();
        this.bystanders.configure(settings);
    }

    /** Does slow one-time work while nobody is playing yet. */
    public void warmUp() {
        CraftView.warmUp(plugin.getServer().getWorlds().getFirst());
        BlockEntities.warmUp();
    }

    // What the jobs need.

    Settings settings() {
        return settings;
    }

    BlockTable table() {
        return table;
    }

    CraftStore store() {
        return store;
    }

    EntityMover mover() {
        return mover;
    }

    BlockData air() {
        return air;
    }

    BlockData water() {
        return water;
    }

    WorldTerrain terrain(World world) {
        return terrains.computeIfAbsent(world.getUID(), id -> new WorldTerrain(world, table));
    }

    /** Keeps players and the world away from blocks that are being lifted or placed. */
    void lock(Job job, Craft craft, Site site) {
        LongOpenHashSet cells = new LongOpenHashSet(craft.blocks.cells.length);
        for (long cell : craft.blocks.cells) {
            long turned = Cells.turn(cell, site.quarters());
            cells.add(Cells.offset(turned, site.x(), site.y(), site.z()));
        }
        locks.put(job, new Lock(craft, site.world(), cells));
        crafts.put(craft.record.id, craft);
    }

    void unlock(Job job) {
        locks.remove(job);
    }

    public boolean isLocked(Block block) {
        return !locks.isEmpty() && lockedByOther(null, block.getWorld(), block.getX(), block.getY(), block.getZ());
    }

    boolean lockedByOther(Craft craft, World world, int x, int y, int z) {
        for (Lock lock : locks.values()) {
            if (lock.craft != craft && lock.world.equals(world.getUID()) && lock.cells.contains(Cells.pack(x, y, z))) {
                return true;
            }
        }
        return false;
    }

    /** Whether another craft that is not in the world is at this point. */
    boolean occupiedByOther(Craft craft, double x, double y, double z) {
        for (Craft other : crafts.values()) {
            if (other != craft && other.isAfloat() && other.world.equals(craft.world) && other.occupies(x, y, z)) {
                return true;
            }
        }
        return false;
    }

    /** Drops a craft that never left the world. */
    void forget(Craft craft) {
        craft.phase = Craft.Phase.GONE;
        crafts.remove(craft.record.id);
    }

    void activate(Craft craft) {
        craft.phase = Craft.Phase.ACTIVE;
        craft.view.smoothing(interval(craft) + 1);
        byClickBox.put(craft.view.clickBox(), craft);
        moveTicket(craft);
    }

    void checkpoint(Craft craft, Site site) {
        craft.record.sites.addFirst(site);
        saveActive(craft);
    }

    void docked(Craft craft, Site site) {
        craft.record.state = State.DOCKED;
        craft.record.sites.removeIf(s -> s != site && s.equals(site));
        release(craft);
        Bystanders.free(craft);
        store.save(craft.record);
    }

    /** Takes a craft away and keeps it on disk until it is recalled. */
    void stow(Craft craft) {
        craft.cargo.closeAll();
        craft.record.state = State.STOWED;
        saveActive(craft);
        release(craft);
    }

    private void saveActive(Craft craft) {
        craft.blocks.describe(craft.record);
        craft.blocks.cargo.forEach((cell, items) ->
            craft.record.payload.cargo().put(cell, org.bukkit.inventory.ItemStack.serializeItemsAsBytes(items)));
        store.save(craft.record);
    }

    private void release(Craft craft) {
        for (Rider rider : new ArrayList<>(craft.riders)) {
            alight(craft, rider);
        }
        dropTicket(craft);
        byClickBox.remove(craft.view.clickBox());
        craft.view.remove();
        craft.phase = Craft.Phase.GONE;
        crafts.remove(craft.record.id);
    }

    // What the rest of the plugin, and tests, use.

    public Messages messages() {
        return messages;
    }

    /** How long block data is kept after docking. */
    public long keepMillis() {
        return settings.keepMillis();
    }

    public CraftTypes types() {
        return types;
    }

    public Collection<Craft> crafts() {
        return Collections.unmodifiableCollection(crafts.values());
    }

    public Craft byClickBox(Entity entity) {
        return byClickBox.get(entity);
    }

    /** The craft this entity is aboard, or null. */
    public Craft carrying(Entity entity) {
        Entity seat = entity.getVehicle();
        return seat == null ? null : bySeat.get(seat);
    }

    /** Average main-thread milliseconds per tick spent by this plugin. */
    public double averageMillis() {
        return averageNanos / 1.0e6;
    }

    /** Main-thread milliseconds spent by this plugin in the last tick. */
    public double lastMillis() {
        return lastTickNanos / 1.0e6;
    }

    public int queuedJobs() {
        return work.size();
    }

    /** Starts lifting the craft at a helm. The outcome is a {@link Craft} or a {@link Refusal}. */
    public void launch(Block helm, CraftType type, String name, Player player, Consumer<Object> done) {
        CraftRecord known = store.byHelm(helm);
        UUID owner = known != null ? known.owner : player != null ? player.getUniqueId() : new UUID(0, 0);
        if (player != null) {
            int active = launching.getOrDefault(owner, 0);
            for (Craft craft : crafts.values()) {
                active += craft.record.owner.equals(owner) && craft.phase != Craft.Phase.LAUNCHING ? 1 : 0;
            }
            if (active >= settings.activePerPlayer()) {
                done.accept(new Refusal("limit-player", "count", active));
                return;
            }
        }
        if (crafts.size() >= settings.activeTotal()) {
            done.accept(new Refusal("limit-total"));
            return;
        }
        launching.merge(owner, 1, Integer::sum);
        String ownerName = known != null ? known.ownerName : player != null ? player.getName() : "Server";
        work.add(new Launch(this, helm, type, name, player, owner, ownerName, known, false, false, result -> {
            launching.computeIfPresent(owner, (id, n) -> n > 1 ? n - 1 : null);
            if (result instanceof Craft craft) {
                boardAll(craft, player);
            }
            done.accept(result);
        }));
    }

    /** Finds the blocks of a craft without touching them. The outcome is a {@code long[]} or a {@link Refusal}. */
    public void inspect(Block helm, CraftType type, Player player, Consumer<Object> done) {
        work.add(new Launch(this, helm, type, "", player, player.getUniqueId(), player.getName(),
            store.byHelm(helm), true, true, done));
    }

    /** Looks again for the blocks of a docked craft. The outcome is the new count or a {@link Refusal}. */
    public void refit(Block helm, CraftType type, Player player, Consumer<Object> done) {
        CraftRecord record = store.byHelm(helm);
        inspect(helm, type, player, result -> {
            if (!(result instanceof long[] cells) || record == null || store.byHelm(helm) != record) {
                done.accept(result instanceof Refusal ? result : new Refusal("changed"));
                return;
            }
            BlockData[] data = new BlockData[cells.length];
            for (int i = 0; i < cells.length; i++) {
                data[i] = helm.getRelative(Cells.x(cells[i]), Cells.y(cells[i]), Cells.z(cells[i])).getBlockData();
            }
            record.rebase(record.site().quarters());
            new Blocks(cells, data).describe(record);
            record.payload = null;
            store.save(record);
            done.accept(cells.length);
        });
    }

    /** Docks a craft near where it is. The outcome is null, or why not. */
    public void dock(Craft craft, Player player, Consumer<Refusal> done) {
        if (craft.phase != Craft.Phase.ACTIVE) {
            done.accept(new Refusal("busy"));
            return;
        }
        if (player == null && settings.probe()) {
            stow(craft);
            done.accept(new Refusal("stowed", "name", craft.record.name));
            return;
        }
        craft.phase = Craft.Phase.DOCKING;
        craft.motion.speed = 0;
        craft.motion.climbSpeed = 0;
        craft.motion.lever = 0;
        work.add(new Dock(this, craft, player, null, done));
    }

    void dockAt(Craft craft, Site site) {
        craft.phase = Craft.Phase.DOCKING;
        work.finish(new Dock(this, craft, null, site, refusal -> { }));
    }

    /** Docks or stows everything now. Used when the server stops. */
    public void dockAll() {
        for (Job job : new ArrayList<>(locks.keySet())) {
            work.finish(job);
        }
        for (Craft craft : new ArrayList<>(crafts.values())) {
            shutDown(craft);
        }
        for (CraftRecord record : store.all()) {
            // The world is saved after plugins stop, so docked crafts no longer need a second copy.
            if (record.state == State.DOCKED && record.payload != null) {
                record.payload = null;
                store.save(record);
            }
        }
    }

    public void dockAll(World world) {
        for (Craft craft : new ArrayList<>(crafts.values())) {
            if (craft.world.equals(world)) {
                shutDown(craft);
            }
        }
        terrains.remove(world.getUID());
    }

    private void shutDown(Craft craft) {
        if (craft.phase == Craft.Phase.LAUNCHING || craft.phase == Craft.Phase.GONE) {
            return;
        }
        craft.phase = Craft.Phase.DOCKING;
        Player prober = prober(craft);
        if (prober == null && settings.probe()) {
            stow(craft);
            return;
        }
        work.finish(new Dock(this, craft, prober, null, refusal -> { }));
        if (craft.phase == Craft.Phase.ACTIVE) {
            stow(craft);
        }
    }

    /** Whoever let go of the controls last still answers for where the craft rolls. */
    private Player lastDriver(Craft craft) {
        return craft.lastPilot == null ? null : plugin.getServer().getPlayer(craft.lastPilot);
    }

    /** What to say about a player who has just died, if a craft did it, or null. */
    public Component deathMessage(Player player) {
        Bystanders.RunOver last = bystanders.runOver(player, tick);
        return last == null ? null
            : messages.get("run-over", "player", player.getName(), "driver", last.driver(), "name", last.craft());
    }

    private Player prober(Craft craft) {
        Player pilot = craft.lastPilot == null ? null : plugin.getServer().getPlayer(craft.lastPilot);
        return pilot != null ? pilot : plugin.getServer().getPlayer(craft.record.owner);
    }

    // Riding.

    /** Seats the pilot and everyone standing aboard. */
    private void boardAll(Craft craft, Player pilot) {
        BoundingBox box = new BoundingBox(
            craft.motion.x, craft.motion.y, craft.motion.z, craft.motion.x, craft.motion.y, craft.motion.z)
            .expand(Math.max(craft.hull.maxX - craft.hull.minX, craft.hull.maxZ - craft.hull.minZ) + 2,
                craft.hull.height() + 3, Math.max(craft.hull.maxX - craft.hull.minX, craft.hull.maxZ - craft.hull.minZ) + 2);
        if (pilot != null && pilot.isOnline() && pilot.getWorld().equals(craft.world)
            && !pilot.isInsideVehicle() && !pilot.isDead()) {
            takeControls(craft, pilot);
        }
        for (Entity entity : craft.world.getNearbyEntities(box, e -> e instanceof LivingEntity)) {
            if (craft.riders.size() >= settings.riders()) {
                break;
            }
            Location at = entity.getLocation();
            if (entity.equals(pilot) || entity.isInsideVehicle() || !entity.getPassengers().isEmpty()
                || entity instanceof Player p && (p.isFlying() || p.isDead())
                || !craft.carries(at.getX(), at.getY(), at.getZ())) {
                continue;
            }
            board(craft, entity, craft.toPlace(at.getX(), at.getY() + Rider.SEAT_HEIGHT, at.getZ()), -1);
        }
    }

    /** Puts a player at the controls: on a seat by the helm if there is one, else where they stand. */
    public boolean takeControls(Craft craft, Player player) {
        Rider rider = craft.rider(player);
        if (rider == null) {
            int seat = seatNearHelm(craft);
            Location at = player.getLocation();
            if (seat >= 0) {
                sit(craft, player, seat);
            } else if (craft.carries(at.getX(), at.getY(), at.getZ())) {
                board(craft, player, craft.toPlace(at.getX(), at.getY() + Rider.SEAT_HEIGHT, at.getZ()), -1);
            } else {
                // In front of the sign, eyes about level with it.
                board(craft, player, craft.placeOf(0.5, -1 + Rider.SEAT_HEIGHT, 0.5), -1);
            }
            if (craft.rider(player) == null) {
                return false;
            }
        }
        craft.pilot = player.getUniqueId();
        craft.lastPilot = craft.pilot;
        craft.idleTicks = 0;
        return true;
    }

    private int seatNearHelm(Craft craft) {
        int best = -1;
        double nearest = 3.5;
        for (int i = 0; i < craft.blocks.cells.length; i++) {
            long cell = craft.blocks.cells[i];
            double distance = Math.sqrt(Math.pow(Cells.x(cell), 2) + Math.pow(Cells.y(cell), 2) + Math.pow(Cells.z(cell), 2));
            if (distance < nearest && isSeat(craft, i) && isFree(craft, i)) {
                nearest = distance;
                best = i;
            }
        }
        return best;
    }

    public boolean isSeat(Craft craft, int cell) {
        return craft.blocks.data[cell] instanceof org.bukkit.block.data.type.Stairs stairs
            && stairs.getHalf() == org.bukkit.block.data.Bisected.Half.BOTTOM;
    }

    private static boolean isFree(Craft craft, int cell) {
        return craft.riders.stream().noneMatch(r -> r.cell == cell);
    }

    /** Seats someone on a block of the craft. Returns false when it is taken or the craft is full. */
    public boolean sit(Craft craft, Entity entity, int cell) {
        if (!isFree(craft, cell)) {
            return false;
        }
        long at = craft.blocks.cells[cell];
        return board(craft, entity, craft.placeOf(Cells.x(at) + 0.5, Cells.y(at) + 0.5, Cells.z(at) + 0.5), cell);
    }

    private boolean board(Craft craft, Entity entity, Vector3d place, int cell) {
        Rider old = craft.rider(entity);
        if (old == null && craft.riders.size() >= settings.riders()) {
            return false;
        }
        boolean wasPilot = entity.getUniqueId().equals(craft.pilot);
        if (old != null) {
            leaveSeat(craft, old);
        }
        Vector3d at = craft.toWorld(place);
        ItemDisplay seat = craft.world.spawn(new Location(craft.world, at.x, at.y, at.z), ItemDisplay.class, e -> {
            e.setPersistent(false);
            e.setTeleportDuration(craft.view.smoothing());
        });
        if (!seat.addPassenger(entity)) {
            seat.remove();
            return false;
        }
        craft.riders.add(new Rider(entity, seat, place, cell));
        bySeat.put(seat, craft);
        if (wasPilot) {
            craft.pilot = entity.getUniqueId();
        }
        return true;
    }

    private void leaveSeat(Craft craft, Rider rider) {
        rider.leaving = true;
        craft.riders.remove(rider);
        bySeat.remove(rider.seat);
        if (rider.entity.getUniqueId().equals(craft.pilot)) {
            craft.pilot = null;
        }
        rider.seat.removePassenger(rider.entity);
        rider.seat.remove();
        bystanders.gotOff(rider.entity, tick);
    }

    /** Takes someone off and stands them where they were, or on top if that is blocked. */
    private void alight(Craft craft, Rider rider) {
        Vector3d at = craft.toWorld(rider.place);
        boolean wasAboard = rider.entity.isValid() && rider.seat.equals(rider.entity.getVehicle());
        leaveSeat(craft, rider);
        if (!wasAboard) {
            return;
        }
        Location feet = new Location(craft.world, at.x, at.y - Rider.SEAT_HEIGHT, at.z,
            rider.entity.getYaw(), rider.entity.getPitch());
        if (rider.cell >= 0) {
            feet.setY(Math.floor(at.y) + 1);
        }
        for (int up = 0; up < 6 && !(open(feet, 0.1) && open(feet, 1.1)); up++) {
            feet.setY(Math.floor(feet.getY()) + 1);
        }
        rider.entity.teleport(feet);
    }

    private static boolean open(Location feet, double above) {
        return feet.clone().add(0, above, 0).getBlock().isPassable();
    }

    /**
     * Someone is getting off a seat. Returns false to keep them on it.
     *
     * @param canRefuse false when the server will take them off whatever the answer
     */
    public boolean dismounting(Entity seat, Entity entity, boolean canRefuse) {
        Craft craft = bySeat.get(seat);
        Rider rider = craft == null ? null : craft.rider(entity);
        if (rider == null || rider.leaving) {
            return true;
        }
        if (canRefuse && !(entity instanceof Player)) {
            return false;
        }
        // Only the sneak key is asked to wait. Teleports, death and other plugins take players off at once.
        if (canRefuse && entity instanceof Player player && player.isSneaking()) {
            if (craft.phase != Craft.Phase.ACTIVE) {
                return false;
            }
            if (craft.speed() > SLOW && (rider.sneakHeld || tick > rider.mayJumpUntil)) {
                if (!rider.sneakHeld) {
                    rider.sneakHeld = true;
                    messages.actionBar(player, "jump-warning");
                }
                rider.mayJumpUntil = tick + 40;
                return false;
            }
        }
        rider.leaving = true;
        craft.riders.remove(rider);
        bySeat.remove(seat);
        if (entity.getUniqueId().equals(craft.pilot)) {
            craft.pilot = null;
            craft.motion.lever = 0;
            craft.idleTicks = 0;
        }
        bystanders.gotOff(entity, tick);
        plugin.getServer().getScheduler().runTask(plugin, seat::remove);
        return true;
    }

    /** Someone aboard is leaving the server. If it is the pilot, the craft stops and docks in their name. */
    public void quit(Player player) {
        Craft craft = carrying(player);
        Rider rider = craft == null ? null : craft.rider(player);
        if (rider == null) {
            return;
        }
        boolean pilot = player.getUniqueId().equals(craft.pilot);
        // Off the seat first: the server would otherwise save the seat with the player and bring it back.
        alight(craft, rider);
        if (pilot && craft.phase == Craft.Phase.ACTIVE) {
            dock(craft, player, refusal -> { });
        }
    }

    /** Draws a craft again after something, such as a kill command, removed its entities. */
    private void redraw(Craft craft) {
        byClickBox.remove(craft.view.clickBox());
        craft.view.begin(craft.motion);
        while (craft.view.spawnNext()) {
            continue;
        }
        byClickBox.put(craft.view.clickBox(), craft);
        for (Rider rider : new ArrayList<>(craft.riders)) {
            if (!rider.seat.isValid()) {
                leaveSeat(craft, rider);
            }
        }
    }

    // The tick.

    public void tick() {
        long start = System.nanoTime();
        tick++;
        for (WorldTerrain terrain : terrains.values()) {
            terrain.beginTick();
        }
        work.run(settings.budgetNanos());
        if (tick % LOAD_CHECK_TICKS == 0) {
            double mspt = plugin.getServer().getAverageTickTime();
            bystanders.forgetOld(tick);
            shedding = mspt > settings.shedAboveMspt() * (shedding ? 0.85 : 1);
        }
        if (!crafts.isEmpty()) {
            for (Craft craft : new ArrayList<>(crafts.values())) {
                if (craft.phase == Craft.Phase.ACTIVE) {
                    tick(craft);
                }
            }
        }
        lastTickNanos = System.nanoTime() - start;
        averageNanos += (lastTickNanos - averageNanos) / 100;
    }

    private int interval(Craft craft) {
        int size = craft.view.size();
        int interval = size <= SMALL ? 1 : size <= MEDIUM ? 2 : 3;
        return shedding ? interval * 2 : interval;
    }

    private void tick(Craft craft) {
        if (!craft.view.valid()) {
            redraw(craft);
        }
        Player pilot = craft.pilot == null ? null : plugin.getServer().getPlayer(craft.pilot);
        Controls controls = pilot != null ? controls(pilot.getCurrentInput())
            : craft.remote != null ? craft.remote : Controls.NONE;
        boolean powered = burnFuel(craft, controls, pilot);

        Motion m = craft.motion;
        double x = m.x;
        double y = m.y;
        double z = m.z;
        float heading = m.heading;
        craft.surroundings.look(craft, crafts.values());
        craft.driver.tick(m, controls, powered);
        lookAhead(craft);
        if ((int) Math.floor(m.x) >> 4 != (int) Math.floor(x) >> 4
            || (int) Math.floor(m.z) >> 4 != (int) Math.floor(z) >> 4) {
            if (!new CraftEnterChunkEvent(craft.record.id, craft.record.owner, craft.type.id(), craft.location())
                .callEvent()) {
                m.x = x;
                m.y = y;
                m.z = z;
                m.speed = 0;
                m.lever = 0;
            } else {
                moveTicket(craft);
            }
        }
        bystanders.shove(craft, x, y, z, heading, pilot != null ? pilot : lastDriver(craft),
            entity -> carrying(entity) != null, tick);
        for (Rider rider : craft.riders) {
            if (rider.sneakHeld && rider.entity instanceof Player player && !player.getCurrentInput().isSneak()) {
                rider.sneakHeld = false;
            }
        }
        if ((tick + craft.tickOffset()) % interval(craft) == 0) {
            sync(craft);
        }
        if (pilot != null) {
            tell(craft, pilot);
        } else if (craft.remote == null) {
            idle(craft);
        }
    }

    /** Asks for the chunks a moving craft will reach soon, so that it seldom has to wait for them. */
    private void lookAhead(Craft craft) {
        Motion m = craft.motion;
        if (m.speed == 0 || (tick + craft.tickOffset()) % LOOK_AHEAD_EVERY != 0) {
            return;
        }
        double way = Math.signum(m.speed);
        double fx = Heading.forwardX(m.heading) * way;
        double fz = Heading.forwardZ(m.heading) * way;
        double far = craft.radius() + Math.abs(m.speed) * LOOK_AHEAD_TICKS;
        WorldTerrain terrain = terrain(craft.world);
        for (double distance = craft.radius(); distance <= far + CHUNK; distance += CHUNK) {
            for (int side = -1; side <= 1; side++) {
                terrain.prepare(m.x + fx * distance - fz * side * CHUNK, m.z + fz * distance + fx * side * CHUNK);
            }
        }
    }

    private void sync(Craft craft) {
        craft.view.smoothing(interval(craft) + 1);
        craft.view.sync(craft.motion);
        for (Rider rider : craft.riders) {
            Vector3d at = craft.toWorld(rider.place);
            Location seat = rider.seat.getLocation();
            if (Math.abs(seat.getX() - at.x) + Math.abs(seat.getY() - at.y) + Math.abs(seat.getZ() - at.z) > 1.0e-4) {
                mover.move(rider.seat, at.x, at.y, at.z);
            }
            if (rider.seat.getTeleportDuration() != craft.view.smoothing()) {
                rider.seat.setTeleportDuration(craft.view.smoothing());
            }
        }
    }

    private static Controls controls(Input input) {
        return new Controls(input.isForward(), input.isBackward(), input.isLeft(), input.isRight(),
            input.isJump(), input.isSprint());
    }

    private void tell(Craft craft, Player pilot) {
        Obstacle met = craft.motion.obstacle;
        String message = switch (met) {
            case SHALLOW -> "hit-shallow";
            case DEEP -> "hit-deep";
            case END_OF_TRACK -> "hit-track";
            case LOADING -> "loading";
            case TERRAIN, NONE -> null;
        };
        if (message != null) {
            messages.actionBar(pilot, message);
            craft.hudQuietUntil = tick + (met == Obstacle.LOADING ? 5 : 30);
        } else if (tick % HUD_TICKS == 0 && tick >= craft.hudQuietUntil) {
            Rider rider = craft.rider(pilot);
            if (rider == null || rider.mayJumpUntil < tick) {
                hud.show(craft, pilot);
            }
        }
    }

    private boolean burnFuel(Craft craft, Controls controls, Player pilot) {
        double rate = craft.type.fuelPerSecond();
        if (rate <= 0) {
            return true;
        }
        boolean lever = craft.type.performance().throttle() == Throttle.LEVER;
        double effort = Math.max(lever ? Math.abs(craft.motion.lever) : 0,
            controls.forward() || controls.back() ? 1 : controls.up() ? 0.5 : 0);
        CraftRecord record = craft.record;
        if (effort > 0) {
            record.fuel = Math.max(0, record.fuel - rate * effort / 20);
        }
        if (record.fuel > 0) {
            return true;
        }
        if (effort > 0 && tick >= craft.nextFuelSearch) {
            record.fuel = craft.cargo.burn(settings.fuels());
            if (record.fuel > 0) {
                return true;
            }
            craft.nextFuelSearch = tick + FUEL_SEARCH_TICKS;
            if (pilot != null) {
                messages.actionBar(pilot, "no-fuel");
                craft.hudQuietUntil = tick + 40;
            }
        }
        return false;
    }

    /** Adds what is in the player's hand to the tank. Returns false when it is not fuel. */
    public boolean refuel(Craft craft, Player player) {
        org.bukkit.inventory.ItemStack item = player.getInventory().getItemInMainHand();
        double seconds = settings.fuels().contains(item.getType()) ? Cargo.seconds(item.getType()) : 0;
        if (seconds <= 0) {
            return false;
        }
        item.subtract();
        craft.record.fuel += seconds;
        craft.nextFuelSearch = 0;
        messages.actionBar(player, "fuelled", "seconds", Math.round(craft.record.fuel));
        return true;
    }

    private void idle(Craft craft) {
        craft.idleTicks++;
        int wait = settings.idleTicks();
        if (craft.idleTicks < wait || !craft.motion.still() && craft.idleTicks < settings.stowAfterTicks()) {
            return;
        }
        if (craft.idleTicks % wait != 0) {
            return;
        }
        Player prober = prober(craft);
        dock(craft, prober, refusal -> {
            if (refusal == null) {
                if (prober != null) {
                    messages.send(prober, "docked", "name", craft.record.name);
                }
            } else if (craft.phase == Craft.Phase.ACTIVE && craft.idleTicks >= settings.stowAfterTicks()) {
                stow(craft);
                if (prober != null) {
                    messages.send(prober, "stowed", "name", craft.record.name);
                }
            }
        });
    }

    // Chunks under crafts stay loaded, or the drawing would vanish with them.

    private void moveTicket(Craft craft) {
        long chunk = (long) ((int) Math.floor(craft.motion.x) >> 4) << 32
            | ((int) Math.floor(craft.motion.z) >> 4) & 0xFFFFFFFFL;
        if (craft.hasTicket && craft.ticketChunk == chunk) {
            return;
        }
        Ticket ticket = new Ticket(craft.world.getUID(), chunk);
        if (tickets.merge(ticket, 1, Integer::sum) == 1) {
            craft.world.addPluginChunkTicket((int) (chunk >> 32), (int) chunk, plugin);
        }
        dropTicket(craft);
        craft.ticketChunk = chunk;
        craft.hasTicket = true;
    }

    private void dropTicket(Craft craft) {
        if (!craft.hasTicket) {
            return;
        }
        craft.hasTicket = false;
        Ticket ticket = new Ticket(craft.world.getUID(), craft.ticketChunk);
        if (tickets.computeIfPresent(ticket, (t, n) -> n > 1 ? n - 1 : null) == null) {
            craft.world.removePluginChunkTicket((int) (craft.ticketChunk >> 32), (int) craft.ticketChunk, plugin);
        }
    }

    /** Remembers cargo on disk after someone has been at it. */
    public void cargoClosed(Craft craft) {
        if (craft.phase == Craft.Phase.ACTIVE) {
            craft.cargo.store();
            saveActive(craft);
        }
    }
}
