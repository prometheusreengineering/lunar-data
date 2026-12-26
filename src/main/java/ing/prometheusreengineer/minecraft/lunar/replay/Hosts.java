package ing.prometheusreengineer.minecraft.lunar.replay;

import java.io.IOException;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;

/**
 * What sends a game's connections here: a hosts file (jdk.net.hosts.file) and a trust store (javax.net.ssl.trustStore),
 * in the folder the game's JVM arguments name. Lunar ignores its own serviceOverride properties in production builds.
 *
 * <p>The certificate is made at each start by the JDK's keytool, and trusted by nothing but that trust store.
 */
final class Hosts {
    static final String AUTHENTICATOR = "authenticator.lunarclientprod.com";
    static final String WEBSOCKET = "websocket.lunarclientprod.com";
    static final String API = "api.lunarclientprod.com";
    static final String SESSION = "sessionserver.mojang.com";

    /**
     * Hosts a game may reach for real. Java resolves only the hosts file's names once it's set, so they are resolved
     * here. On a clean machine Lunar downloads the vanilla jar and the loader's libraries when it starts, and Fabric API;
     * from 26.3, authlib looks its endpoints up in Mojang's discovery document.
     */
    private static final List<String> REAL = List.of("textures.lunarclientcdn.com", "maven-cache.lunarclientprod.com",
            "cdn.modrinth.com", "launcher.mojang.com", "launchermeta.mojang.com", "piston-data.mojang.com",
            "piston-meta.mojang.com", "libraries.minecraft.net", "resources.download.minecraft.net", "repo1.maven.org",
            "maven.fabricmc.net", "maven.minecraftforge.net", "files.minecraftforge.net",
            "discovery.minecraftservices.com", "raw.githubusercontent.com");
    private static final String PASSWORD = "changeit"; // cacerts' own

    private Hosts() {}

    /** Writes {@code hosts} and {@code trust.p12} into {@code folder}, and returns the TLS the served hosts answer with. */
    static SSLContext prepare(Path folder, List<String> served, List<String> alsoReal) throws Exception {
        Files.createDirectories(folder);
        List<String> lines = new ArrayList<>(List.of("127.0.0.1 localhost"));
        served.forEach(host -> lines.add("127.0.0.1 " + host));
        try {
            lines.add("127.0.0.1 " + InetAddress.getLocalHost().getHostName());
        } catch (UnknownHostException e) {
            // the machine's own name is only a convenience
        }
        List<String> real = new ArrayList<>(REAL);
        real.addAll(alsoReal);
        for (String host : real) {
            try {
                lines.add(InetAddress.getByName(host).getHostAddress() + " " + host);
            } catch (UnknownHostException e) {
                System.out.println("not resolved, left out: " + host);
            }
        }
        Files.write(folder.resolve("hosts"), lines);

        Path server = folder.resolve("server.p12");
        Path certificate = folder.resolve("server.pem");
        Path trust = folder.resolve("trust.p12");
        Files.deleteIfExists(server);
        keytool("-genkeypair", "-alias", "server", "-keyalg", "EC", "-groupname", "secp256r1", "-validity", "7", "-dname",
                "CN=Prometheus replay", "-ext", "san=" + served.stream().map(h -> "dns:" + h).collect(Collectors.joining(",")),
                "-storetype", "PKCS12", "-storepass", PASSWORD, "-keystore", server.toString());
        keytool("-exportcert", "-rfc", "-alias", "server", "-file", certificate.toString(), "-storepass", PASSWORD,
                "-keystore", server.toString());
        // the JDK's own CAs, for the real hosts, and this certificate
        Files.write(trust, Files.readAllBytes(Path.of(System.getProperty("java.home"), "lib", "security", "cacerts")));
        keytool("-importcert", "-noprompt", "-alias", "prometheus-replay", "-file", certificate.toString(), "-storepass",
                PASSWORD, "-keystore", trust.toString());

        KeyStore keys = KeyStore.getInstance(server.toFile(), PASSWORD.toCharArray());
        KeyManagerFactory managers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        managers.init(keys, PASSWORD.toCharArray());
        SSLContext tls = SSLContext.getInstance("TLS");
        tls.init(managers.getKeyManagers(), null, null);
        Files.delete(server);
        return tls;
    }

    private static void keytool(String... arguments) throws IOException, InterruptedException {
        List<String> command = new ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin", "keytool").toString()));
        command.addAll(List.of(arguments));
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        String output = new String(process.getInputStream().readAllBytes());
        if (process.waitFor() != 0) {
            throw new IOException("keytool " + arguments[0] + ": " + output);
        }
    }
}
