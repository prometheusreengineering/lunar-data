package ing.prometheusreengineer.minecraft.lunar.replay;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

/**
 * A published recording: JSON lines, a header ({@code version}, {@code recordedAt}, {@code lunar}) and then each call's
 * {@code rpc} ({@code service method}), {@code fields}, its answer for people to read, and {@code output}, the same in
 * protobuf, as Base64.
 */
final class Recording {
    static final int VERSION = 1;

    private final Map<String, byte[]> answers = new HashMap<>();

    static Recording read(Path file) throws IOException {
        Recording recording = new Recording();
        boolean header = true;
        for (String text : Files.readAllLines(file)) {
            JsonObject line = JsonParser.parseString(text).getAsJsonObject();
            if (header) {
                if (line.get("version").getAsInt() != VERSION) {
                    throw new IOException(file + " is version " + line.get("version") + ", this replay reads " + VERSION);
                }
                header = false;
                continue;
            }
            recording.answers.put(line.get("rpc").getAsString(), Base64.getDecoder().decode(line.get("output").getAsString()));
        }
        return recording;
    }

    /** A call's {@code service method}, from its envelope. */
    static String name(Map<Integer, byte[]> call) {
        byte[] none = new byte[0];
        return new String(call.getOrDefault(2, none), StandardCharsets.UTF_8) + " "
                + new String(call.getOrDefault(3, none), StandardCharsets.UTF_8);
    }

    byte[] answer(String name) {
        return answers.get(name);
    }
}
