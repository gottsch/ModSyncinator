package gottsch.modsyncinator.core.nbt;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads and writes uncompressed Java Edition NBT. Entries we know nothing about,
 * and the order they came in, survive a round trip.
 *
 * @author Mark Gottschling on 12/19/2026
 */
public final class Nbt {
    public static final byte BYTE = 1;
    public static final byte STRING = 8;
    public static final byte LIST = 9;
    public static final byte COMPOUND = 10;
    private static final int MAX_DEPTH = 64;

    private Nbt() {}

    /**
     * A value with its NBT type. Compounds hold a {@code Map<String, Tag>},
     * lists a {@link ListValue}, and arrays a {@code Number[]}.
     */
    public record Tag(byte type, Object value) {

        public static Tag string(String value) {
            return new Tag(STRING, value);
        }

        @SuppressWarnings("unchecked")
        public Map<String, Tag> compound() throws IOException {
            if (type != COMPOUND) {
                throw new IOException("Expected an NBT compound but found type " + type);
            }
            return (Map<String, Tag>) value;
        }

        public ListValue list() throws IOException {
            if (type != LIST) {
                throw new IOException("Expected an NBT list but found type " + type);
            }
            return (ListValue) value;
        }
    }

    public record ListValue(byte elementType, List<Tag> items) {}

    /** The outermost compound and its name, which is normally empty. */
    public record Root(String name, Tag tag) {}

    public static Root read(byte[] bytes) throws IOException {
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes))) {
            byte type = in.readByte();
            if (type != COMPOUND) {
                throw new IOException("Not an uncompressed NBT file");
            }
            Root root = new Root(in.readUTF(), readTag(in, type, 0));
            if (in.available() > 0) {
                throw new IOException("Unexpected data after the end of the NBT file");
            }
            return root;
        }
    }

    public static byte[] write(Root root) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            out.writeByte(root.tag().type());
            out.writeUTF(root.name());
            writeTag(out, root.tag());
        }
        return bytes.toByteArray();
    }

    private static Tag readTag(DataInputStream in, byte type, int depth) throws IOException {
        if (depth > MAX_DEPTH) {
            throw new IOException("The NBT data is nested too deeply");
        }
        Object value = switch (type) {
            case 1 -> in.readByte();
            case 2 -> in.readShort();
            // Floats (5) and doubles (6) are kept as raw bits, so unusual NaNs survive.
            case 3, 5 -> in.readInt();
            case 4, 6 -> in.readLong();
            case 7, 11, 12 -> readArray(in, type);
            case STRING -> in.readUTF();
            case LIST -> readList(in, depth);
            case COMPOUND -> {
                Map<String, Tag> entries = new LinkedHashMap<>();
                for (byte t; (t = in.readByte()) != 0; ) {
                    entries.put(in.readUTF(), readTag(in, t, depth + 1));
                }
                yield entries;
            }
            default -> throw new IOException("Unknown NBT type " + type);
        };
        return new Tag(type, value);
    }

    private static ListValue readList(DataInputStream in, int depth) throws IOException {
        byte elementType = in.readByte();
        int size = in.readInt();
        if (elementType == 0 && size > 0) {
            throw new IOException("The NBT list has no element type");
        }
        List<Tag> items = new ArrayList<>();
        for (int i = 0; i < size; i++) {
            items.add(readTag(in, elementType, depth + 1));
        }
        return new ListValue(elementType, items);
    }

    private static Number[] readArray(DataInputStream in, byte type) throws IOException {
        int size = in.readInt();
        int width = type == 7 ? 1 : type == 11 ? 4 : 8;
        // available() is exact for an in-memory stream, so a bogus size can't exhaust memory.
        if (size < 0 || (long) size * width > in.available()) {
            throw new IOException("The NBT array size is invalid");
        }
        Number[] values = new Number[size];
        for (int i = 0; i < size; i++) {
            switch (type) {
                case 7 -> values[i] = in.readByte();
                case 11 -> values[i] = in.readInt();
                default -> values[i] = in.readLong();
            }
        }
        return values;
    }

    private static void writeTag(DataOutputStream out, Tag tag) throws IOException {
        switch (tag.type()) {
            case 1 -> out.writeByte((Byte) tag.value());
            case 2 -> out.writeShort((Short) tag.value());
            case 3, 5 -> out.writeInt((Integer) tag.value());
            case 4, 6 -> out.writeLong((Long) tag.value());
            case 7, 11, 12 -> {
                Number[] values = (Number[]) tag.value();
                out.writeInt(values.length);
                for (Number n : values) {
                    switch (tag.type()) {
                        case 7 -> out.writeByte(n.byteValue());
                        case 11 -> out.writeInt(n.intValue());
                        default -> out.writeLong(n.longValue());
                    }
                }
            }
            case STRING -> out.writeUTF((String) tag.value());
            case LIST -> {
                ListValue list = tag.list();
                out.writeByte(list.elementType());
                out.writeInt(list.items().size());
                for (Tag item : list.items()) {
                    writeTag(out, item);
                }
            }
            case COMPOUND -> {
                for (var entry : tag.compound().entrySet()) {
                    out.writeByte(entry.getValue().type());
                    out.writeUTF(entry.getKey());
                    writeTag(out, entry.getValue());
                }
                out.writeByte(0);
            }
            default -> throw new IOException("Unknown NBT type " + tag.type());
        }
    }
}
