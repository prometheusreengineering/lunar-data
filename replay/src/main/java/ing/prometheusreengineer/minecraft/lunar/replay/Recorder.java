package ing.prometheusreengineer.minecraft.lunar.replay;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * Passes a game's connections on to Lunar's real servers, and gives {@link Published} what the RPC websocket answers.
 * Nothing else is read: not the sign-in, which goes through unread, nor the headers and the handshake, which carry the
 * account's session. Nothing is written but what {@link Published} lets through.
 */
final class Recorder implements Server.Handler {
    static final List<String> SERVED = List.of(Hosts.AUTHENTICATOR, Hosts.WEBSOCKET);

    private final Published published;

    Recorder(Published published) {
        this.published = published;
    }

    @Override
    public void handle(Server.Request request, InputStream in, OutputStream out) throws Exception {
        if (!request.upgrade() || !SERVED.contains(request.host())) {
            Server.respond(out, "404 Not Found");
            return;
        }
        try (SSLSocket real = (SSLSocket) SSLSocketFactory.getDefault().createSocket(request.host(), 443)) {
            SSLParameters checks = real.getSSLParameters();
            checks.setEndpointIdentificationAlgorithm("HTTPS");
            real.setSSLParameters(checks);
            OutputStream toServer = real.getOutputStream();
            StringBuilder head = new StringBuilder(request.method() + " " + request.path() + " HTTP/1.1\r\n");
            request.headers().forEach((name, value) -> {
                if (!name.equals("sec-websocket-extensions")) { // compressed frames couldn't be read here
                    head.append(name).append(": ").append(value).append("\r\n");
                }
            });
            toServer.write(head.append("\r\n").toString().getBytes(StandardCharsets.ISO_8859_1));
            toServer.flush();
            InputStream fromServer = new BufferedInputStream(real.getInputStream());
            String status = Server.line(fromServer);
            StringBuilder answer = new StringBuilder(status + "\r\n");
            Server.headers(fromServer).forEach((name, value) -> answer.append(name).append(": ").append(value).append("\r\n"));
            out.write(answer.append("\r\n").toString().getBytes(StandardCharsets.ISO_8859_1));
            out.flush();
            System.out.println(request.host() + ": " + status);

            boolean rpcs = request.host().equals(Hosts.WEBSOCKET);
            Map<String, String> calls = new ConcurrentHashMap<>();
            Thread up = Server.daemon("to " + request.host(), () -> {
                try (real) {
                    pass(in, toServer, rpcs ? message -> call(message, calls) : null, 1);
                }
            });
            pass(fromServer, out, rpcs ? message -> response(message, calls) : null, 0);
            up.interrupt();
        }
    }

    private interface Reader {
        void read(byte[] message) throws Exception;
    }

    /** Forwards every frame as it came; {@code reader} also gets the messages, but for the first {@code unread}. */
    private static void pass(InputStream in, OutputStream out, Reader reader, int unread) throws IOException {
        WebSocket socket = new WebSocket(in, out);
        ByteArrayOutputStream message = new ByteArrayOutputStream();
        while (true) {
            WebSocket.Frame frame = socket.frame();
            out.write(frame.raw());
            out.flush();
            if (reader == null || frame.opcode() >= 0x8) {
                continue;
            }
            message.writeBytes(frame.payload());
            if (!frame.last()) {
                continue;
            }
            byte[] whole = message.toByteArray();
            message.reset();
            if (unread > 0) {
                unread--;
                continue;
            }
            try {
                reader.read(whole);
            } catch (Exception | LinkageError e) {
                System.out.println("a message couldn't be recorded: " + e);
            }
        }
    }

    private static void call(byte[] message, Map<String, String> calls) {
        Map<Integer, byte[]> call = Wire.read(message);
        calls.put(HexFormat.of().formatHex(call.getOrDefault(1, new byte[0])), Recording.name(call));
    }

    private void response(byte[] message, Map<String, String> calls) throws Exception {
        byte[] response = Wire.read(message).get(1);
        if (response == null) {
            return; // a push: other players, mostly
        }
        Map<Integer, byte[]> fields = Wire.read(response);
        String name = calls.remove(HexFormat.of().formatHex(fields.getOrDefault(1, new byte[0])));
        if (name != null) {
            published.take(name, fields.getOrDefault(2, new byte[0]));
        }
    }
}
