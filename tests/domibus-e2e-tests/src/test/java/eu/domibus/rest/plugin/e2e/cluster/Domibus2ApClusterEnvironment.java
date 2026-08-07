package eu.domibus.rest.plugin.e2e.cluster;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.images.builder.ImageFromDockerfile;

import java.io.File;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;

/**
 * Manages a 2-Access Point (domibus-blue and domibus-red) environment using Java Testcontainers with embedded H2 database.
 * <p>
 * Supports two execution target modes via system property 'domibus.e2e.target':
 * <ul>
 *     <li><b>testcontainers</b> (default): Builds and launches isolated H2 Testcontainers dynamically.</li>
 *     <li><b>docker</b>: Connects to a pre-running local Docker Compose setup (localhost:8080 and localhost:8081).</li>
 * </ul>
 */
public class Domibus2ApClusterEnvironment {

    private static final Logger LOG = LoggerFactory.getLogger(Domibus2ApClusterEnvironment.class);

    private static Network network;
    private static GenericContainer<?> domibusBlue;
    private static GenericContainer<?> domibusRed;

    private static String blueBaseUrl;
    private static String redBaseUrl;
    private static boolean initialized = false;

    public static synchronized void startEnvironmentIfNeeded() {
        if (initialized) {
            return;
        }

        String target = System.getProperty("domibus.e2e.target", "testcontainers").toLowerCase();

        if ("docker".equals(target) || "local".equals(target)) {
            LOG.info("Using local Docker H2 environment target...");
            blueBaseUrl = System.getProperty("domibus.blue.url", "http://localhost:8080/domibus");
            redBaseUrl = System.getProperty("domibus.red.url", "http://localhost:8081/domibus");
            waitForHttpReady(blueBaseUrl);
            waitForHttpReady(redBaseUrl);
            DomibusUserBootstrapper.bootstrapPluginUser(blueBaseUrl, "blue_plugin", "Test-123", "default");
            DomibusUserBootstrapper.bootstrapPluginUser(redBaseUrl, "red_plugin", "Test-123", "red");

            Path root = findWorkspaceRoot();
            DomibusUserBootstrapper.uploadPmode(blueBaseUrl, "blue_plugin", "Test-123", new File(root.toFile(), "docker/2ap/pmodes/blue-pMode.xml"));
            DomibusUserBootstrapper.uploadPmode(redBaseUrl, "red_plugin", "Test-123", new File(root.toFile(), "docker/2ap/pmodes/red-pMode.xml"));

            initialized = true;
            return;
        }

        LOG.info("Initializing 2-AP cluster with Java Testcontainers (H2 profile)...");

        Path rootPath = findWorkspaceRoot();
        File dockerfile = new File(rootPath.toFile(), "docker/Dockerfile.h2");

        if (!dockerfile.exists()) {
            throw new IllegalStateException("Dockerfile.h2 not found at: " + dockerfile.getAbsolutePath());
        }

        network = Network.newNetwork();

        ImageFromDockerfile image = new ImageFromDockerfile("domibus-rest-2ap-h2:latest", false)
                .withFileFromPath(".", rootPath);

        LOG.info("Starting AP1 (domibus-blue)...");
        domibusBlue = new GenericContainer<>(image)
                .withNetwork(network)
                .withNetworkAliases("domibus-blue")
                .withExposedPorts(8080)
                .waitingFor(Wait.forHttp("/domibus/").forStatusCode(200).withStartupTimeout(Duration.ofMinutes(5)));

        domibusBlue.start();
        blueBaseUrl = "http://" + domibusBlue.getHost() + ":" + domibusBlue.getMappedPort(8080) + "/domibus";
        LOG.info("AP1 (domibus-blue) ready at: {}", blueBaseUrl);

        LOG.info("Starting AP2 (domibus-red)...");
        domibusRed = new GenericContainer<>(image)
                .withNetwork(network)
                .withNetworkAliases("domibus-red")
                .withExposedPorts(8080)
                .waitingFor(Wait.forHttp("/domibus/").forStatusCode(200).withStartupTimeout(Duration.ofMinutes(5)));

        domibusRed.start();
        redBaseUrl = "http://" + domibusRed.getHost() + ":" + domibusRed.getMappedPort(8080) + "/domibus";
        LOG.info("AP2 (domibus-red) ready at: {}", redBaseUrl);

        DomibusUserBootstrapper.bootstrapPluginUser(blueBaseUrl, "blue_plugin", "Test-123", "default");
        DomibusUserBootstrapper.bootstrapPluginUser(redBaseUrl, "red_plugin", "Test-123", "red");

        DomibusUserBootstrapper.uploadPmode(blueBaseUrl, "blue_plugin", "Test-123", new File(rootPath.toFile(), "docker/2ap/pmodes/blue-pMode.xml"));
        DomibusUserBootstrapper.uploadPmode(redBaseUrl, "red_plugin", "Test-123", new File(rootPath.toFile(), "docker/2ap/pmodes/red-pMode.xml"));

        initialized = true;
    }

    public static synchronized void stopEnvironment() {
        if (!initialized) {
            return;
        }

        if (domibusBlue != null && domibusBlue.isRunning()) {
            domibusBlue.stop();
        }
        if (domibusRed != null && domibusRed.isRunning()) {
            domibusRed.stop();
        }
        if (network != null) {
            network.close();
        }

        initialized = false;
        LOG.info("2-AP H2 Testcontainers cluster stopped.");
    }

    public static String getBlueBaseUrl() {
        startEnvironmentIfNeeded();
        return blueBaseUrl;
    }

    public static String getRedBaseUrl() {
        startEnvironmentIfNeeded();
        return redBaseUrl;
    }

    private static Path findWorkspaceRoot() {
        Path current = Paths.get("").toAbsolutePath();
        while (current != null) {
            if (new File(current.toFile(), "pom.xml").exists() && new File(current.toFile(), "docker/Dockerfile.h2").exists()) {
                return current;
            }
            current = current.getParent();
        }
        return Paths.get("/Users/ionperpegel/projects/domibus-rest-plugin");
    }

    private static void waitForHttpReady(String baseUrl) {
        HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
        HttpRequest request = HttpRequest.newBuilder().uri(URI.create(baseUrl + "/")).GET().build();

        long deadline = System.currentTimeMillis() + 180_000;
        while (System.currentTimeMillis() < deadline) {
            try {
                HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
                if (response.statusCode() >= 200 && response.statusCode() < 400) {
                    LOG.info("Endpoint ready: {}", baseUrl);
                    return;
                }
            } catch (Exception ignored) {
            }
            try {
                Thread.sleep(2000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new RuntimeException(e);
            }
        }
        throw new IllegalStateException("Endpoint failed to respond ready within timeout: " + baseUrl);
    }
}
