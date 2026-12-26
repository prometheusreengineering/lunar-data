package ing.prometheusreengineer.minecraft.lunar.replay;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.protobuf.Descriptors.FieldDescriptor;
import com.google.protobuf.Message;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * What is published of a session: the fields listed here, of the calls listed here. Anything else, so anything Lunar adds
 * later, is left out before the file is written, and a raw recording never exists. Left out on purpose: outfits (named by
 * the player), gifts (who sent them), dates, coins, friends, chats and hosted worlds.
 *
 * <p>Needs Lunar's jar on the class path, for its messages; the replay doesn't.
 */
final class Published {
    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();
    private static final String PACKAGE = "lunarclient.websocket.";
    /** What has to be there for a replay to be worth publishing. */
    private static final List<String> NEEDED = List.of("cosmetic.v2.CosmeticService Login", "emote.v1.EmoteService Login",
            "spray.v1.SprayService Login", "badge.v1.BadgeService Login");
    /** Each call's answer, and its published fields: a message's own are all left out unless listed too. */
    private static final Map<String, Set<String>> FIELDS = Map.of(
            "cosmetic.v2.CosmeticService Login", Set.of("logo_color", "logo_color.color", "logo_always_show", "plus_color",
                    "plus_color.color", "plus_hidden", "available_lunar_plus_colors", "available_lunar_plus_colors.color",
                    "available_logo_colors", "available_logo_colors.color", "available_logo_colors.color.color",
                    "available_logo_colors.name", "selected_logo_color", "selected_logo_color.color",
                    "lunar_plus_free_cosmetic_ids", "owned_cosmetics", "owned_cosmetics.cosmetic_id",
                    "has_all_cosmetics_flag", "favorite_cosmetic_ids", "artist_tools", "tester_tools"),
            "emote.v1.EmoteService Login", Set.of("owned_emote_ids", "equipped_emote_ids", "lunar_plus_free_emote_id",
                    "lunar_plus_free_emote_ids", "owned_emotes", "owned_emotes.emote_id", "has_all_emotes_flag",
                    "equipped_emotes", "equipped_emotes.emote_id", "equipped_emotes.slot_number",
                    "equipped_emotes.attached_jam_id"),
            "spray.v1.SprayService Login", Set.of("owned_sprays", "owned_sprays.spray_id", "equipped_sprays",
                    "equipped_sprays.spray_id", "equipped_sprays.slot_number", "lunar_plus_free_spray_id",
                    "lunar_plus_free_spray_ids", "has_all_sprays_flag", "max_active_sprays"),
            "badge.v1.BadgeService Login", Set.of("owned_badges", "owned_badges.badge_id", "owned_badges.is_lunar_plus",
                    "equipped_badge_id", "has_all_badges_flag"),
            "jam.v1.JamService Login", Set.of("owned_jams", "owned_jams.jam_id"),
            "store.v1.StoreService Login", Set.of("incoming_gift_privacy"),
            "promotion.v1.PromotionService Login", Set.of("corner_exempt", "show_ads", "outplayed_promotion_state",
                    "medal_promotion_state"),
            "serverdiscovery.v1.ServerDiscoveryService Login", Set.of("total_servers", "game_types", "game_types.name",
                    "game_types.emoji"));

    private final Path file;
    private final String lunar;
    private final Map<String, Message> answers = new TreeMap<>();

    Published(Path file, String lunar) {
        this.file = file;
        this.lunar = lunar;
    }

    /** Takes an answer if it's one to publish, and writes the file once everything needed is in. */
    synchronized void take(String name, byte[] output) throws Exception {
        String call = name.startsWith(PACKAGE) ? name.substring(PACKAGE.length()) : name;
        Set<String> fields = FIELDS.get(call);
        if (fields == null || answers.containsKey(name)) {
            return;
        }
        // cosmetic.v2.CosmeticService Login -> com.lunarclient.websocket.cosmetic.v2.LoginResponse
        String type = "com.lunarclient.websocket." + call.substring(0, call.lastIndexOf('.')) + "."
                + call.substring(call.indexOf(' ') + 1) + "Response";
        Message whole = ((Message) Class.forName(type).getMethod("getDefaultInstance").invoke(null))
                .newBuilderForType().mergeFrom(output).build();
        answers.put(name, only(whole, "", fields));
        System.out.println("recorded " + name);
        if (NEEDED.stream().allMatch(needed -> answers.containsKey(PACKAGE + needed))) {
            write();
        }
    }

    private static Message only(Message message, String path, Set<String> fields) {
        Message.Builder kept = message.newBuilderForType(); // without the fields this Lunar doesn't know
        for (Map.Entry<FieldDescriptor, Object> field : message.getAllFields().entrySet()) {
            FieldDescriptor type = field.getKey();
            String name = path + type.getName();
            if (!fields.contains(name)) {
                continue;
            }
            boolean nested = type.getJavaType() == FieldDescriptor.JavaType.MESSAGE;
            if (type.isRepeated()) {
                for (Object value : (List<?>) field.getValue()) {
                    kept.addRepeatedField(type, nested ? only((Message) value, name + ".", fields) : value);
                }
            } else {
                kept.setField(type, nested ? only((Message) field.getValue(), name + ".", fields) : field.getValue());
            }
        }
        return kept.build();
    }

    private void write() throws IOException {
        JsonObject header = new JsonObject();
        header.addProperty("type", "recording");
        header.addProperty("version", Recording.VERSION);
        header.addProperty("recordedAt", Instant.now().toString());
        header.addProperty("lunar", lunar);
        StringBuilder out = new StringBuilder(GSON.toJson(header)).append('\n');
        answers.forEach((name, message) -> {
            JsonObject line = new JsonObject();
            line.addProperty("rpc", name);
            line.addProperty("fields", message.toString().replaceAll("\\s+", " ").trim());
            line.addProperty("output", Base64.getEncoder().encodeToString(message.toByteArray()));
            out.append(GSON.toJson(line)).append('\n');
        });
        Path part = file.resolveSibling(file.getFileName() + ".part");
        Files.writeString(part, out);
        Files.move(part, file, StandardCopyOption.REPLACE_EXISTING);
    }
}
