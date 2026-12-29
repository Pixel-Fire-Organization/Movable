package dev.pixelfire.movable.core;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.pixelfire.movable.core.geom.Cells;
import dev.pixelfire.movable.core.store.CraftCodec;
import dev.pixelfire.movable.core.store.CraftRecord;
import java.io.IOException;
import java.util.Arrays;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CodecTest {
    private static CraftRecord sample() {
        CraftRecord record = new CraftRecord(UUID.randomUUID(), UUID.randomUUID(), "Someone", "car", "Rusty");
        record.trusted.add(UUID.randomUUID());
        record.fuel = 12.5;
        record.state = CraftRecord.State.ACTIVE;
        record.sites.add(new CraftRecord.Site(UUID.randomUUID(), 10, 64, -20, 3, 99));
        record.cells = new long[] {0, Cells.pack(1, 0, -1)};
        record.palette = new String[] {"minecraft:oak_wall_sign[facing=north]", "minecraft:chest"};
        record.blocks = new int[] {0, 1};
        record.payload = CraftRecord.Payload.empty();
        record.payload.tiles().put(1, new byte[] {1, 2, 3});
        return record;
    }

    @Test
    void recordsRoundTrip() throws IOException {
        CraftRecord before = sample();
        CraftRecord after = CraftCodec.decode(CraftCodec.encode(before));
        assertEquals(before.id, after.id);
        assertEquals(before.trusted, after.trusted);
        assertEquals(before.sites, after.sites);
        assertEquals(before.state, after.state);
        assertArrayEquals(before.cells, after.cells);
        assertArrayEquals(before.palette, after.palette);
        assertArrayEquals(before.payload.tiles().get(1), after.payload.tiles().get(1));
        before.payload = null;
        assertNull(CraftCodec.decode(CraftCodec.encode(before)).payload);
    }

    @Test
    void damagedFilesFailCleanly() {
        byte[] good = CraftCodec.encode(sample());
        for (int length = 0; length < good.length; length++) {
            byte[] cut = Arrays.copyOf(good, length);
            assertThrows(IOException.class, () -> CraftCodec.decode(cut));
        }
        for (int i = 0; i < good.length; i++) {
            byte[] bad = good.clone();
            bad[i] = (byte) 0xFF;
            try {
                CraftCodec.decode(bad);
            } catch (IOException expected) {
                // Refusing is fine. Any other exception, or running out of memory, is not.
            }
        }
    }

    @Test
    void olderSitesFollowARebase() {
        CraftRecord record = sample();
        record.rebase(3);
        assertEquals(0, record.site().quarters());
        record.rebase(1);
        assertEquals(3, record.site().quarters());
    }
}
