package ing.prometheusreengineer.minecraft.lunar.replay;

import java.io.EOFException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Lunar's servers, played back. Every RPC gets what the real server answered it in the recording. The sign-in is the one
 * thing made up, as it's never recorded: the authenticator's exchange, with a key and a session made here, and Mojang's
 * {@code join}. The game's player is offline, so there is no real session to send anywhere.
 */
final class Replay implements Server.Handler {
    static final List<String> SERVED = List.of(Hosts.AUTHENTICATOR, Hosts.WEBSOCKET, Hosts.API, Hosts.SESSION);

    /** What the patch answers itself: a call that gets here would have reached Lunar. */
    private static final Pattern PATCHED =
            Pattern.compile("lunarclient\\.websocket\\.(cosmetic|emote|spray|badge)\\.v\\d+\\.\\w+ \\w+");
    private static final SecureRandom RANDOM = new SecureRandom();
    // the session's exp claim, read as an int by Lunar: 2033
    private static final long EXPIRY = 2_000_000_000L;

    private final Recording recording;
    private final Consumer<String> unanswered;
    private final Consumer<String> changes;

    Replay(Recording recording, Consumer<String> unanswered, Consumer<String> changes) {
        this.recording = recording;
        this.unanswered = unanswered;
        this.changes = changes;
    }

    @Override
    public void handle(Server.Request request, InputStream in, OutputStream out) throws Exception {
        if (request.upgrade() && (request.host().equals(Hosts.AUTHENTICATOR) || request.host().equals(Hosts.WEBSOCKET))) {
            String accept = Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-1").digest(
                    (request.headers().get("sec-websocket-key") + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11")
                            .getBytes(StandardCharsets.US_ASCII)));
            out.write(("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
                    + "Sec-WebSocket-Accept: " + accept + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            out.flush();
            WebSocket socket = new WebSocket(in, out);
            if (request.host().equals(Hosts.AUTHENTICATOR)) {
                signIn(socket);
            } else {
                answer(socket);
            }
        } else if (request.host().equals(Hosts.SESSION) && request.path().startsWith("/session/minecraft/join")) {
            Server.respond(out, "204 No Content");
        } else {
            unanswered.accept(request.method() + " " + request.host() + request.path().replaceFirst("\\?.*", ""));
            Server.respond(out, "404 Not Found");
        }
    }

    /** Hello, EncryptionRequest (1: public key, 2: random bytes), EncryptionResponse (1: secret, 2: the bytes), AuthSuccess. */
    private void signIn(WebSocket socket) throws Exception {
        if (!Wire.read(socket.read()).containsKey(1)) {
            throw new IllegalStateException("the sign-in didn't start with a hello");
        }
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(1024);
        KeyPair pair = generator.generateKeyPair();
        byte[] nonce = random(4);
        socket.send(Wire.field(1, Wire.join(Wire.field(1, pair.getPublic().getEncoded()), Wire.field(2, nonce))));

        byte[] response = Wire.read(socket.read()).get(2);
        if (response == null) {
            throw new IllegalStateException("the game couldn't answer the sign-in's encryption request");
        }
        Map<Integer, byte[]> sealed = Wire.read(response);
        Cipher rsa = Cipher.getInstance("RSA/ECB/PKCS1Padding");
        rsa.init(Cipher.DECRYPT_MODE, pair.getPrivate());
        byte[] secret = rsa.doFinal(sealed.get(1));
        rsa.init(Cipher.DECRYPT_MODE, pair.getPrivate());
        if (!Arrays.equals(nonce, rsa.doFinal(sealed.get(2)))) {
            throw new IllegalStateException("the sign-in's random bytes came back wrong");
        }

        byte[] iv = random(12);
        Cipher aes = Cipher.getInstance("AES/GCM/NoPadding");
        aes.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(secret, "AES"), new GCMParameterSpec(128, iv));
        Base64.Encoder url = Base64.getUrlEncoder().withoutPadding();
        String session = url.encodeToString("{\"alg\":\"none\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8)) + "."
                + url.encodeToString(("{\"sub\":\"replay\",\"exp\":" + EXPIRY + "}").getBytes(StandardCharsets.UTF_8)) + ".";
        socket.send(Wire.field(2, Wire.field(2, Wire.join(iv, aes.doFinal(session.getBytes(StandardCharsets.UTF_8))))));
        System.out.println("signed in");
        try {
            while (true) {
                socket.read(); // Lunar hangs up once it has the session
            }
        } catch (EOFException e) {
            // it did
        }
    }

    /** The handshake, then RPCs: 1: request id, 2: service, 3: method, 4: input. */
    private void answer(WebSocket socket) throws Exception {
        socket.read();
        while (true) {
            Map<Integer, byte[]> call = Wire.read(socket.read());
            String name = Recording.name(call);
            if (PATCHED.matcher(name).matches()) {
                changes.accept(name);
            }
            byte[] output = recording.answer(name);
            if (output == null) {
                unanswered.accept(name);
                continue;
            }
            socket.send(Wire.field(1, Wire.join(Wire.field(1, call.getOrDefault(1, new byte[0])), Wire.field(2, output))));
        }
    }

    private static byte[] random(int length) {
        byte[] bytes = new byte[length];
        RANDOM.nextBytes(bytes);
        return bytes;
    }
}
