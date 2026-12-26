package ing.prometheusreengineer.minecraft.lunar.replay;

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/** One direction or both of RFC 6455, binary messages only and without extensions. */
final class WebSocket {
    private final InputStream in;
    private final OutputStream out;

    WebSocket(InputStream in, OutputStream out) {
        this.in = in;
        this.out = out;
    }

    /** A frame as it came, and what's in it. */
    record Frame(int first, byte[] payload, byte[] raw) {
        int opcode() {
            return first & 0x0F;
        }

        boolean last() {
            return (first & 0x80) != 0;
        }
    }

    Frame frame() throws IOException {
        ByteArrayOutputStream raw = new ByteArrayOutputStream();
        int first = take(raw);
        int second = take(raw);
        long length = second & 0x7F;
        int bytes = length == 126 ? 2 : length == 127 ? 8 : 0;
        if (bytes > 0) {
            length = 0;
            for (int i = 0; i < bytes; i++) {
                length = length << 8 | take(raw);
            }
        }
        if (length < 0 || length > 64 << 20) {
            throw new IOException("a frame of " + length + " bytes");
        }
        byte[] mask = (second & 0x80) != 0 ? take(raw, 4) : null;
        byte[] payload = take(raw, (int) length);
        if (mask != null) {
            for (int i = 0; i < payload.length; i++) {
                payload[i] ^= mask[i & 3];
            }
        }
        return new Frame(first, payload, raw.toByteArray());
    }

    /** The next data message, answering pings on the way; EOFException once the client closes. */
    byte[] read() throws IOException {
        ByteArrayOutputStream message = new ByteArrayOutputStream();
        while (true) {
            Frame frame = frame();
            switch (frame.opcode()) {
                case 0x8 -> {
                    send(0x8, frame.payload());
                    throw new EOFException();
                }
                case 0x9 -> send(0xA, frame.payload());
                case 0xA -> {}
                default -> {
                    message.writeBytes(frame.payload());
                    if (frame.last()) {
                        return message.toByteArray();
                    }
                }
            }
        }
    }

    void send(byte[] payload) throws IOException {
        send(0x2, payload);
    }

    private synchronized void send(int opcode, byte[] payload) throws IOException {
        ByteArrayOutputStream frame = new ByteArrayOutputStream();
        frame.write(0x80 | opcode);
        if (payload.length < 126) {
            frame.write(payload.length);
        } else {
            int bytes = payload.length < 65536 ? 2 : 8;
            frame.write(bytes == 2 ? 126 : 127);
            for (int i = bytes - 1; i >= 0; i--) {
                frame.write((int) ((long) payload.length >>> 8 * i));
            }
        }
        frame.writeBytes(payload);
        out.write(frame.toByteArray());
        out.flush();
    }

    private int take(ByteArrayOutputStream raw) throws IOException {
        int b = in.read();
        if (b < 0) {
            throw new EOFException();
        }
        raw.write(b);
        return b;
    }

    private byte[] take(ByteArrayOutputStream raw, int length) throws IOException {
        byte[] bytes = in.readNBytes(length);
        if (bytes.length != length) {
            throw new EOFException();
        }
        raw.writeBytes(bytes);
        return bytes;
    }
}
