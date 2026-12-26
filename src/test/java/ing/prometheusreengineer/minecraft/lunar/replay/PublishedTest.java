package ing.prometheusreengineer.minecraft.lunar.replay;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.protobuf.Timestamp;
import com.lunarclient.common.v1.Color;
import com.lunarclient.common.v1.GiftInfo;
import com.lunarclient.common.v1.Uuid;
import com.lunarclient.common.v1.UuidAndUsername;
import com.lunarclient.websocket.badge.v1.OwnedBadge;
import com.lunarclient.websocket.cosmetic.v2.LoginResponse;
import com.lunarclient.websocket.cosmetic.v2.Outfit;
import com.lunarclient.websocket.cosmetic.v2.OwnedCosmetic;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** What is published of a made-up session that holds everything a real one can leak. */
public class PublishedTest {
    private static final String PACKAGE = "lunarclient.websocket.";

    @TempDir
    Path folder;

    /** The published file of a made-up session. */
    public static Path session(Path folder) throws Exception {
        Path file = folder.resolve("published.jsonl");
        Published published = new Published(file, "26.108");
        published.take(PACKAGE + "friend.v1.FriendService Login", "SecretFriend".getBytes(StandardCharsets.UTF_8));
        published.take(PACKAGE + "cosmetic.v2.CosmeticService Login", cosmetics());
        published.take(PACKAGE + "emote.v1.EmoteService Login", com.lunarclient.websocket.emote.v1.LoginResponse.newBuilder()
                .addOwnedEmoteIds(7).build().toByteArray());
        published.take(PACKAGE + "spray.v1.SprayService Login", com.lunarclient.websocket.spray.v1.LoginResponse.newBuilder()
                .setMaxActiveSprays(3).build().toByteArray());
        assertFalse(Files.exists(file), "not before everything needed is in");
        published.take(PACKAGE + "badge.v1.BadgeService Login", com.lunarclient.websocket.badge.v1.LoginResponse.newBuilder()
                .addOwnedBadges(OwnedBadge.newBuilder().setBadgeId(12)).build().toByteArray());
        published.take(PACKAGE + "store.v1.StoreService Login", com.lunarclient.websocket.store.v1.LoginResponse.newBuilder()
                .setCoins(987654321).build().toByteArray());
        return file;
    }

    private static byte[] cosmetics() {
        return LoginResponse.newBuilder().setLogoColor(Color.newBuilder().setColor(255)).setRankName("SecretRank")
                .addOwnedCosmetics(OwnedCosmetic.newBuilder().setCosmeticId(10032)
                        .setGrantedAt(Timestamp.newBuilder().setSeconds(1555555555))
                        .setGiftInfo(GiftInfo.newBuilder().setMessage("SecretMessage").setGiftedBy(UuidAndUsername.newBuilder()
                                .setUsername("SecretFriend").setUuid(Uuid.newBuilder().setHigh64(5).setLow64(6)))))
                .addOutfits(Outfit.newBuilder().setName("SecretOutfit")).build().toByteArray();
    }

    @Test
    void onlyListedFieldsAreLeft() throws Exception {
        Path file = session(folder);
        String text = Files.readString(file);
        Recording recording = Recording.read(file);
        LoginResponse kept = LoginResponse.parseFrom(recording.answer(PACKAGE + "cosmetic.v2.CosmeticService Login"));
        assertEquals(LoginResponse.newBuilder().setLogoColor(Color.newBuilder().setColor(255))
                .addOwnedCosmetics(OwnedCosmetic.newBuilder().setCosmeticId(10032)).build(), kept);
        assertArrayEquals(new byte[0], recording.answer(PACKAGE + "store.v1.StoreService Login"), "no coins");
        assertFalse(text.contains("Secret") || text.contains("Friend"), text);
        assertEquals(6, text.lines().count(), text);
        assertTrue(text.contains("26.108"));
    }
}
