package ing.prometheusreengineer.minecraft.lunar.replay;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket.Listener;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.KeyStore;
import java.security.PublicKey;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The replay as a game sees it: over TLS, trusting the trust store it wrote. */
public class ReplayTest {
    private static final byte[] SECRET = "0123456789abcdef".getBytes(StandardCharsets.UTF_8);

    @TempDir
    Path folder;

    private final List<String> unanswered = new CopyOnWriteArrayList<>();
    private final List<String> changes = new CopyOnWriteArrayList<>();
    private final BlockingQueue<byte[]> received = new LinkedBlockingQueue<>();
    private Server server;
    private HttpClient client;

    @BeforeEach
    void start() throws Exception {
        System.setProperty("jdk.httpclient.allowRestrictedHeaders", "host");
        Recording recording = Recording.read(PublishedTest.session(folder));
        // "localhost" only for this test's client: a game finds the real names in the hosts file
        List<String> served = List.of(Hosts.AUTHENTICATOR, Hosts.WEBSOCKET, "localhost");
        server = new Server(Hosts.prepare(folder, served, List.of()), 0, new Replay(recording, unanswered::add, changes::add));
        KeyStore trusted = KeyStore.getInstance(folder.resolve("trust.p12").toFile(), "changeit".toCharArray());
        TrustManagerFactory managers = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        managers.init(trusted);
        SSLContext tls = SSLContext.getInstance("TLS");
        tls.init(null, managers.getTrustManagers(), null);
        client = HttpClient.newBuilder().sslContext(tls).version(HttpClient.Version.HTTP_1_1).build();
    }

    @AfterEach
    void stop() throws Exception {
        server.close();
    }

    private java.net.http.WebSocket connect(String host) throws Exception {
        return client.newWebSocketBuilder().header("Host", host).buildAsync(URI.create("wss://localhost:" + server.port()),
                new Listener() {
                    @Override
                    public CompletionStage<?> onBinary(java.net.http.WebSocket socket, ByteBuffer data, boolean last) {
                        byte[] bytes = new byte[data.remaining()];
                        data.get(bytes);
                        received.add(bytes);
                        socket.request(1);
                        return null;
                    }
                }).get(10, TimeUnit.SECONDS);
    }

    private byte[] next() throws Exception {
        byte[] message = received.poll(10, TimeUnit.SECONDS);
        assertTrue(message != null, "no answer");
        return message;
    }

    private static void send(java.net.http.WebSocket socket, byte[] message) throws Exception {
        socket.sendBinary(ByteBuffer.wrap(message), true).get(10, TimeUnit.SECONDS);
    }

    private static byte[] call(String service, String method, byte[] id) {
        return Wire.join(Wire.field(1, id), Wire.field(2, service.getBytes(StandardCharsets.UTF_8)),
                Wire.field(3, method.getBytes(StandardCharsets.UTF_8)), Wire.field(4, new byte[0]));
    }

    @Test
    void aGameSignsInAndGetsTheRecordedAnswers() throws Exception {
        java.net.http.WebSocket authenticator = connect(Hosts.AUTHENTICATOR);
        send(authenticator, Wire.field(1, new byte[0]));
        Map<Integer, byte[]> request = Wire.read(Wire.read(next()).get(1));
        PublicKey key = KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(request.get(1)));
        Cipher rsa = Cipher.getInstance("RSA/ECB/PKCS1Padding");
        rsa.init(Cipher.ENCRYPT_MODE, key);
        byte[] secret = rsa.doFinal(SECRET);
        rsa.init(Cipher.ENCRYPT_MODE, key);
        send(authenticator, Wire.field(2, Wire.join(Wire.field(1, secret), Wire.field(2, rsa.doFinal(request.get(2))))));
        byte[] sealed = Wire.read(Wire.read(next()).get(2)).get(2);
        Cipher aes = Cipher.getInstance("AES/GCM/NoPadding");
        aes.init(Cipher.DECRYPT_MODE, new SecretKeySpec(SECRET, "AES"), new GCMParameterSpec(128, Arrays.copyOf(sealed, 12)));
        assertEquals(3, new String(aes.doFinal(sealed, 12, sealed.length - 12), StandardCharsets.UTF_8).split("\\.", -1).length);

        java.net.http.WebSocket rpcs = connect(Hosts.WEBSOCKET);
        send(rpcs, Wire.field(1, new byte[] {1})); // the handshake
        byte[] id = {4, 2};
        send(rpcs, call("lunarclient.websocket.friend.v1.FriendService", "Login", id));
        send(rpcs, call("lunarclient.websocket.badge.v1.BadgeService", "Login", id));
        Map<Integer, byte[]> response = Wire.read(Wire.read(next()).get(1));
        assertArrayEquals(id, response.get(1));
        assertEquals(12, com.lunarclient.websocket.badge.v1.LoginResponse.parseFrom(response.get(2)).getOwnedBadges(0).getBadgeId());
        assertEquals(List.of("lunarclient.websocket.friend.v1.FriendService Login"), unanswered);
        assertEquals(List.of("lunarclient.websocket.badge.v1.BadgeService Login"), changes, "the patch answers it itself");
    }

    @Test
    void mojangsJoinIsAcceptedAndTheRestIsListed() throws Exception {
        assertEquals(204, status(Hosts.SESSION, "/session/minecraft/join"));
        assertEquals(404, status(Hosts.API, "/jams?os=x"));
        assertEquals(List.of("POST " + Hosts.API + "/jams"), unanswered);
    }

    private int status(String host, String path) throws Exception {
        return client.send(HttpRequest.newBuilder(URI.create("https://localhost:" + server.port() + path)).header("Host", host)
                .POST(HttpRequest.BodyPublishers.ofString("{}")).build(), HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    @Test
    void theHostsFileSendsLunarHere() throws Exception {
        assertTrue(Files.readAllLines(folder.resolve("hosts")).contains("127.0.0.1 " + Hosts.WEBSOCKET));
    }
}
