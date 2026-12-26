package ing.prometheusreengineer.minecraft.lunar.replay;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.CountDownLatch;
import java.util.function.Consumer;

/**
 * {@code java -jar lunar-replay.jar serve|record [--name value]...}, on port 443 ({@code --port}), Lunar's.
 *
 * <p>{@code serve} plays {@code --recording} back ({@link Replay}) and lists calls in {@code --unanswered} (nothing
 * recorded) and {@code --changes} (the patch answers those itself). {@code record} passes everything on to Lunar's servers
 * and writes {@code --out} ({@link Recorder}); it needs Lunar's {@code lunar.jar} next to this one. Both write the
 * {@code hosts} and {@code trust.p12} the game needs into {@code --setup}.
 */
public final class Main {
    private Main() {}

    public static void main(String[] args) throws Exception {
        Map<String, String> options = new HashMap<>();
        for (int i = 1; i < args.length; i += 2) {
            if (!args[i].startsWith("--") || i + 1 == args.length) {
                throw new IllegalArgumentException("expected --name value, got " + args[i]);
            }
            options.put(args[i].substring(2), args[i + 1]);
        }
        Path setup = Path.of(options.getOrDefault("setup", "."));
        int port = Integer.parseInt(options.getOrDefault("port", "443"));
        Server server;
        switch (args.length == 0 ? "" : args[0]) {
            case "serve" -> {
                Recording recording = Recording.read(Path.of(options.getOrDefault("recording", "published.jsonl")));
                Replay replay = new Replay(recording, list(options.get("unanswered")), list(options.get("changes")));
                server = new Server(Hosts.prepare(setup, Replay.SERVED, List.of()), port, replay);
            }
            case "record" -> {
                Path out = Path.of(options.getOrDefault("out", "published.jsonl"));
                server = new Server(Hosts.prepare(setup, Recorder.SERVED,
                        List.of(Hosts.API, Hosts.SESSION, "api.minecraftservices.com")), port,
                        new Recorder(new Published(out, lunarVersion())));
            }
            default -> {
                System.err.println("usage: lunar-replay serve|record [--name value]...");
                System.exit(2);
                return;
            }
        }
        System.out.println(args[0] + ": listening on 127.0.0.1:" + server.port());
        new CountDownLatch(1).await();
    }

    private static String lunarVersion() throws IOException {
        try (InputStream in = Main.class.getResourceAsStream("/lunarBuildData.txt")) {
            if (in == null) {
                throw new IOException("lunar.jar isn't next to this jar");
            }
            Properties build = new Properties();
            build.load(in);
            return build.getProperty("lunarVersion");
        }
    }

    /** Appends each line to {@code file}, starting it empty; nothing without a file. */
    private static Consumer<String> list(String file) throws IOException {
        if (file == null) {
            return line -> {};
        }
        Path path = Path.of(file);
        Files.writeString(path, "");
        return line -> {
            try {
                synchronized (path) {
                    Files.writeString(path, line + "\n", StandardOpenOption.APPEND);
                }
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        };
    }
}
