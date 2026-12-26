package ing.prometheusreengineer.minecraft.lunar.replay;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLServerSocket;

/** A TLS listener on loopback for every host sent here, which tells them apart by the {@code Host} header. */
final class Server implements Closeable {
    /** A request, its body read; {@code headers} are lower case. */
    record Request(String method, String host, String path, Map<String, String> headers, byte[] body) {
        boolean upgrade() {
            return "websocket".equalsIgnoreCase(headers.get("upgrade"));
        }
    }

    interface Handler {
        void handle(Request request, InputStream in, OutputStream out) throws Exception;
    }

    private final SSLServerSocket socket;

    Server(SSLContext tls, int port, Handler handler) throws IOException {
        socket = (SSLServerSocket) tls.getServerSocketFactory().createServerSocket();
        socket.setReuseAddress(true);
        socket.bind(new InetSocketAddress(InetAddress.getLoopbackAddress(), port));
        daemon("accept", () -> {
            while (!socket.isClosed()) {
                Socket client = socket.accept();
                daemon("connection", () -> serve(client, handler));
            }
        });
    }

    int port() {
        return socket.getLocalPort();
    }

    interface Task {
        void run() throws Exception;
    }

    static Thread daemon(String name, Task task) {
        Thread thread = new Thread(() -> {
            try {
                task.run();
            } catch (EOFException | java.net.SocketException | javax.net.ssl.SSLException e) {
                // the other side hung up
            } catch (Exception e) {
                System.out.println(name + ": " + e);
            }
        }, "lunar-replay " + name);
        thread.setDaemon(true);
        thread.start();
        return thread;
    }

    private static void serve(Socket client, Handler handler) throws Exception {
        try (client) {
            InputStream in = new BufferedInputStream(client.getInputStream());
            String[] line = line(in).split(" ");
            if (line.length < 2) {
                return;
            }
            Map<String, String> headers = headers(in);
            String host = headers.getOrDefault("host", "").replaceFirst(":\\d+$", "").toLowerCase(Locale.ROOT);
            byte[] body = in.readNBytes(Integer.parseInt(headers.getOrDefault("content-length", "0")));
            handler.handle(new Request(line[0], host, line[1], headers, body), in, client.getOutputStream());
        }
    }

    static Map<String, String> headers(InputStream in) throws IOException {
        Map<String, String> headers = new LinkedHashMap<>();
        for (String line = line(in); !line.isEmpty(); line = line(in)) {
            int colon = line.indexOf(':');
            if (colon > 0) {
                headers.put(line.substring(0, colon).trim().toLowerCase(Locale.ROOT), line.substring(colon + 1).trim());
            }
        }
        return headers;
    }

    static String line(InputStream in) throws IOException {
        ByteArrayOutputStream line = new ByteArrayOutputStream();
        for (int b = in.read(); b != '\n'; b = in.read()) {
            if (b < 0) {
                throw new EOFException();
            }
            if (b != '\r') {
                line.write(b);
            }
        }
        return line.toString(StandardCharsets.ISO_8859_1);
    }

    static void respond(OutputStream out, String status) throws IOException {
        out.write(("HTTP/1.1 " + status + "\r\n" + (status.startsWith("204") ? "" : "Content-Length: 0\r\n")
                + "Connection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        out.flush();
    }

    @Override
    public void close() throws IOException {
        socket.close();
    }
}
