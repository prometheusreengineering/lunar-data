package ing.prometheusreengineer.minecraft.lunar.launch;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;

/**
 * The game's main class: signs Lunar in as Verity's player, then starts Lunar. Lunar takes its account from its launcher's
 * accounts.json, not from the game arguments, so this writes the one the arguments name there. The recording's token is
 * on the runner only while the game runs; the replay's player is offline and has none.
 */
public final class Launch {
    private Launch() {}

    public static void main(String[] args) throws Throwable {
        List<String> arguments = Arrays.asList(args);
        String name = after(arguments, "--username");
        String id = after(arguments, "--uuid").replace("-", "");
        Instant expires = Instant.now().plus(1, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
        String accounts = accounts(name, id, after(arguments, "--accessToken"), expires);
        Path file = Paths.get(System.getProperty("lunar.dataDir"), "settings", "game", "accounts.json");
        Files.createDirectories(file.getParent());
        Files.write(file, accounts.getBytes(StandardCharsets.UTF_8));
        Class.forName("com.moonsworth.lunar.genesis.Genesis").getMethod("main", String[].class).invoke(null, (Object) args);
    }

    static String accounts(String name, String id, String token, Instant expires) {
        if (token.length() < 20) { // Lunar reads the expiry of an offline player's too
            token = part("{\"alg\":\"none\",\"typ\":\"JWT\"}") + "."
                    + part("{\"sub\":\"offline\",\"exp\":" + expires.getEpochSecond() + "}") + ".";
        }
        return String.format("{\"activeAccountLocalId\": \"%1$s\", \"accounts\": {\"%1$s\": {\"accessToken\": \"%3$s\", "
                + "\"accessTokenExpiresAt\": \"%4$s\", \"eligibleForMigration\": false, \"hasMultipleProfiles\": false, "
                + "\"legacy\": false, \"persistent\": true, \"localId\": \"%1$s\", \"refreshToken\": \"none\", "
                + "\"remoteId\": \"%1$s\", \"minecraftProfile\": {\"id\": \"%1$s\", \"name\": \"%2$s\"}, "
                + "\"type\": \"Xbox\", \"username\": \"%2$s\"}}}\n", id, name, token, expires);
    }

    private static String part(String json) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(json.getBytes(StandardCharsets.UTF_8));
    }

    private static String after(List<String> arguments, String name) {
        int at = arguments.indexOf(name);
        if (at < 0 || at + 1 == arguments.size()) {
            throw new IllegalArgumentException("no " + name);
        }
        return arguments.get(at + 1);
    }
}
