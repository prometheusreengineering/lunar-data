package ing.prometheusreengineer.minecraft.lunar.replay;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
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
        List<String> arguments = List.of(args);
        String name = after(arguments, "--username");
        String id = after(arguments, "--uuid").replace("-", "");
        String token = after(arguments, "--accessToken");
        Instant expires = Instant.now().plus(1, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
        if (token.length() < 20) { // Lunar reads the expiry of an offline player's too
            Base64.Encoder url = Base64.getUrlEncoder().withoutPadding();
            token = url.encodeToString("{\"alg\":\"none\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8)) + "."
                    + url.encodeToString(("{\"sub\":\"offline\",\"exp\":" + expires.getEpochSecond() + "}")
                            .getBytes(StandardCharsets.UTF_8)) + ".";
        }
        String account = """
                {"activeAccountLocalId": "%1$s", "accounts": {"%1$s": {"accessToken": "%3$s", "accessTokenExpiresAt": "%4$s",
                 "eligibleForMigration": false, "hasMultipleProfiles": false, "legacy": false, "persistent": true,
                 "localId": "%1$s", "refreshToken": "none", "remoteId": "%1$s",
                 "minecraftProfile": {"id": "%1$s", "name": "%2$s"}, "type": "Xbox", "username": "%2$s"}}}
                """.formatted(id, name, token, expires);
        Path file = Path.of(System.getProperty("lunar.dataDir"), "settings", "game", "accounts.json");
        Files.createDirectories(file.getParent());
        Files.writeString(file, account);
        Class.forName("com.moonsworth.lunar.genesis.Genesis").getMethod("main", String[].class).invoke(null, (Object) args);
    }

    private static String after(List<String> arguments, String name) {
        int at = arguments.indexOf(name);
        if (at < 0 || at + 1 == arguments.size()) {
            throw new IllegalArgumentException("no " + name);
        }
        return arguments.get(at + 1);
    }
}
