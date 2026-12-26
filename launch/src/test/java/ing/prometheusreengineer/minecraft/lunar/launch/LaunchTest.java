package ing.prometheusreengineer.minecraft.lunar.launch;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.time.Instant;
import java.util.Base64;
import org.junit.jupiter.api.Test;

/** The accounts.json Lunar signs in with. */
class LaunchTest {
    private static final Instant EXPIRES = Instant.parse("2030-01-02T03:04:05Z");

    private static JsonObject account(String token) {
        JsonObject file = JsonParser.parseString(Launch.accounts("Verity", "0123abcd", token, EXPIRES)).getAsJsonObject();
        assertEquals("0123abcd", file.get("activeAccountLocalId").getAsString());
        return file.getAsJsonObject("accounts").getAsJsonObject("0123abcd");
    }

    @Test
    void aSignedInPlayerKeepsTheirToken() {
        JsonObject account = account("a-token-longer-than-twenty");
        assertEquals("a-token-longer-than-twenty", account.get("accessToken").getAsString());
        assertEquals("2030-01-02T03:04:05Z", account.get("accessTokenExpiresAt").getAsString());
        assertEquals("Verity", account.getAsJsonObject("minecraftProfile").get("name").getAsString());
        assertEquals("0123abcd", account.getAsJsonObject("minecraftProfile").get("id").getAsString());
    }

    @Test
    void anOfflinePlayersTokenOnlySaysWhenItExpires() {
        String[] token = account("0").get("accessToken").getAsString().split("\\.", -1);
        assertEquals(3, token.length);
        assertEquals("", token[2], "unsigned");
        JsonObject claims = JsonParser.parseString(new String(Base64.getUrlDecoder().decode(token[1]))).getAsJsonObject();
        assertEquals("offline", claims.get("sub").getAsString());
        assertEquals(EXPIRES.getEpochSecond(), claims.get("exp").getAsLong());
    }
}
