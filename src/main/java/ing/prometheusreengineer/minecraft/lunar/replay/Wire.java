package ing.prometheusreengineer.minecraft.lunar.replay;

import java.io.ByteArrayOutputStream;
import java.util.HashMap;
import java.util.Map;

/**
 * As much of protobuf's wire format as Lunar's envelopes need, so the replay runs without Lunar's classes, which can't be
 * published: messages of length-delimited fields.
 */
final class Wire {
    private Wire() {}

    /** A message's length-delimited fields by number, the last one when repeated; other kinds are skipped. */
    static Map<Integer, byte[]> read(byte[] message) {
        Map<Integer, byte[]> fields = new HashMap<>();
        int[] at = {0};
        while (at[0] < message.length) {
            long tag = varint(message, at);
            switch ((int) tag & 7) {
                case 0 -> varint(message, at);
                case 1 -> at[0] += 8;
                case 5 -> at[0] += 4;
                case 2 -> {
                    int length = (int) varint(message, at);
                    if (length < 0 || length > message.length - at[0]) {
                        throw new IllegalArgumentException("not a protobuf message");
                    }
                    byte[] value = new byte[length];
                    System.arraycopy(message, at[0], value, 0, length);
                    at[0] += length;
                    fields.put((int) (tag >>> 3), value);
                }
                default -> throw new IllegalArgumentException("not a protobuf message");
            }
        }
        return fields;
    }

    private static long varint(byte[] message, int[] at) {
        long value = 0;
        for (int shift = 0; shift < 64; shift += 7) {
            if (at[0] >= message.length) {
                throw new IllegalArgumentException("not a protobuf message");
            }
            byte b = message[at[0]++];
            value |= (long) (b & 0x7F) << shift;
            if (b >= 0) {
                return value;
            }
        }
        throw new IllegalArgumentException("not a protobuf message");
    }

    /** One length-delimited field. */
    static byte[] field(int number, byte[] value) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        varint(out, number << 3 | 2);
        varint(out, value.length);
        out.writeBytes(value);
        return out.toByteArray();
    }

    static byte[] join(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] part : parts) {
            out.writeBytes(part);
        }
        return out.toByteArray();
    }

    private static void varint(ByteArrayOutputStream out, int value) {
        for (; (value & ~0x7F) != 0; value >>>= 7) {
            out.write(value & 0x7F | 0x80);
        }
        out.write(value);
    }
}
