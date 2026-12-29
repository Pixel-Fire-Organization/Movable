package dev.pixelfire.movable.core.store;

import dev.pixelfire.movable.core.store.CraftRecord.Payload;
import dev.pixelfire.movable.core.store.CraftRecord.Site;
import dev.pixelfire.movable.core.store.CraftRecord.State;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Reads and writes craft records. Every count read from a file is checked before it is trusted. */
public final class CraftCodec {
    private static final int MAGIC = 0x4D4F5642;
    private static final int VERSION = 1;
    private static final int MAX_ENTRIES = 1 << 20;
    private static final int MAX_BLOB = 1 << 26;

    private CraftCodec() {
    }

    public static byte[] encode(CraftRecord record) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(1024 + record.cells.length * 12);
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            out.writeInt(MAGIC);
            out.writeInt(VERSION);
            uuid(out, record.id);
            uuid(out, record.owner);
            out.writeUTF(record.ownerName);
            out.writeUTF(record.type);
            out.writeUTF(record.name);
            out.writeInt(record.trusted.size());
            for (UUID trusted : record.trusted) {
                uuid(out, trusted);
            }
            out.writeDouble(record.fuel);
            out.writeByte(record.state.ordinal());
            out.writeInt(record.sites.size());
            for (Site site : record.sites) {
                uuid(out, site.world());
                out.writeInt(site.x());
                out.writeInt(site.y());
                out.writeInt(site.z());
                out.writeByte(site.quarters());
                out.writeLong(site.time());
            }
            out.writeInt(record.palette.length);
            for (String state : record.palette) {
                out.writeUTF(state);
            }
            out.writeInt(record.cells.length);
            for (int i = 0; i < record.cells.length; i++) {
                out.writeLong(record.cells[i]);
                out.writeInt(record.blocks[i]);
            }
            out.writeBoolean(record.payload != null);
            if (record.payload != null) {
                blobs(out, record.payload.tiles());
                blobs(out, record.payload.cargo());
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return bytes.toByteArray();
    }

    public static CraftRecord decode(byte[] bytes) throws IOException {
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes))) {
            if (in.readInt() != MAGIC) {
                throw new IOException("not a craft file");
            }
            int version = in.readInt();
            if (version != VERSION) {
                throw new IOException("craft file version " + version + " is not supported");
            }
            CraftRecord record = new CraftRecord(uuid(in), uuid(in), in.readUTF(), in.readUTF(), in.readUTF());
            int trusted = count(in);
            for (int i = 0; i < trusted; i++) {
                record.trusted.add(uuid(in));
            }
            record.fuel = in.readDouble();
            int state = in.readUnsignedByte();
            if (state >= State.values().length) {
                throw new IOException("unknown craft state " + state);
            }
            record.state = State.values()[state];
            int sites = count(in);
            for (int i = 0; i < sites; i++) {
                record.sites.add(new Site(
                    uuid(in), in.readInt(), in.readInt(), in.readInt(), in.readByte() & 3, in.readLong()));
            }
            String[] palette = new String[count(in)];
            for (int i = 0; i < palette.length; i++) {
                palette[i] = in.readUTF();
            }
            record.palette = palette;
            int cells = count(in);
            record.cells = new long[cells];
            record.blocks = new int[cells];
            for (int i = 0; i < cells; i++) {
                record.cells[i] = in.readLong();
                record.blocks[i] = in.readInt();
                if (record.blocks[i] < 0 || record.blocks[i] >= palette.length) {
                    throw new IOException("cell " + i + " names a block state that is not in the file");
                }
            }
            if (sites == 0 || cells == 0) {
                throw new IOException("craft file has no blocks or no location");
            }
            if (in.readBoolean()) {
                record.payload = new Payload(blobs(in, cells), blobs(in, cells));
            }
            return record;
        }
    }

    private static void blobs(DataOutputStream out, Map<Integer, byte[]> blobs) throws IOException {
        out.writeInt(blobs.size());
        for (Map.Entry<Integer, byte[]> entry : blobs.entrySet()) {
            out.writeInt(entry.getKey());
            out.writeInt(entry.getValue().length);
            out.write(entry.getValue());
        }
    }

    private static Map<Integer, byte[]> blobs(DataInputStream in, int cells) throws IOException {
        int count = count(in);
        Map<Integer, byte[]> out = new HashMap<>();
        for (int i = 0; i < count; i++) {
            int cell = in.readInt();
            int length = in.readInt();
            if (cell < 0 || cell >= cells || length < 0 || length > MAX_BLOB || length > in.available()) {
                throw new IOException("damaged block entity entry");
            }
            out.put(cell, in.readNBytes(length));
        }
        return out;
    }

    private static int count(DataInputStream in) throws IOException {
        int count = in.readInt();
        if (count < 0 || count > MAX_ENTRIES || count > in.available()) {
            throw new IOException("damaged count " + count);
        }
        return count;
    }

    private static void uuid(DataOutputStream out, UUID id) throws IOException {
        out.writeLong(id.getMostSignificantBits());
        out.writeLong(id.getLeastSignificantBits());
    }

    private static UUID uuid(DataInputStream in) throws IOException {
        return new UUID(in.readLong(), in.readLong());
    }
}
