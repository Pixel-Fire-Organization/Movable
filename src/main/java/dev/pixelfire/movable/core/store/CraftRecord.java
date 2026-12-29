package dev.pixelfire.movable.core.store;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Everything about a craft that outlives the server process. */
public final class CraftRecord {
    public enum State { DOCKED, ACTIVE, STOWED }

    /** Somewhere the craft stands or stood: where its helm was and how far it was turned from its stored cells. */
    public record Site(UUID world, int x, int y, int z, int quarters, long time) {
    }

    /**
     * What is needed to rebuild the craft from nothing.
     *
     * @param tiles block entity data by cell index
     * @param cargo contents that replace what is in {@code tiles}, by cell index
     */
    public record Payload(Map<Integer, byte[]> tiles, Map<Integer, byte[]> cargo) {
        public static Payload empty() {
            return new Payload(new HashMap<>(), new HashMap<>());
        }
    }

    public final UUID id;
    public UUID owner;
    public String ownerName;
    public String type;
    public String name;
    public final Set<UUID> trusted = new HashSet<>();
    public double fuel;
    public State state = State.DOCKED;
    /** Newest first. Never empty once launched. */
    public final List<Site> sites = new ArrayList<>();
    /** Positions relative to the helm, which is the first cell. */
    public long[] cells = new long[0];
    /** Distinct block states, as text. */
    public String[] palette = new String[0];
    /** Palette entry of each cell. */
    public int[] blocks = new int[0];
    /** Null once the world itself is sure to have the craft. */
    public Payload payload;

    public CraftRecord(UUID id, UUID owner, String ownerName, String type, String name) {
        this.id = id;
        this.owner = owner;
        this.ownerName = ownerName;
        this.type = type;
        this.name = name;
    }

    public Site site() {
        return sites.getFirst();
    }

    /** Stored cells have been replaced by ones read at a site turned this far; older sites follow suit. */
    public void rebase(int quarters) {
        sites.replaceAll(s ->
            new Site(s.world, s.x, s.y, s.z, Math.floorMod(s.quarters - quarters, 4), s.time));
    }
}
