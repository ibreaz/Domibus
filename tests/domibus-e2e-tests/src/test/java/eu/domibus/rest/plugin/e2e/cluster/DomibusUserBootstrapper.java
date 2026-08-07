package eu.domibus.rest.plugin.e2e.cluster;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

/**
 * Helper to bootstrap plugin users and upload PModes on AP instances via Domibus REST APIs.
 */
public class DomibusUserBootstrapper {

    private static final Logger LOG = LoggerFactory.getLogger(DomibusUserBootstrapper.class);

    public static void bootstrapPluginUser(String baseUrl, String pluginUser, String pluginPassword, String domain) {
        LOG.info("Bootstrapping plugin user [{}] on domain [{}] at {}", pluginUser, domain, baseUrl);

        try {
            CookieManager cookieManager = new CookieManager();
            HttpClient client = HttpClient.newBuilder()
                    .cookieHandler(cookieManager)
                    .connectTimeout(Duration.ofSeconds(10))
                    .build();

            // 1. Login as Admin
            String loginJson = "{\"username\":\"admin\",\"password\":\"123456\"}";
            HttpRequest loginRequest = HttpRequest.newBuilder()
                    .uri(URI.create(baseUrl + "/rest/public/security/authentication"))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(loginJson))
                    .build();

            HttpResponse<String> loginResponse = client.send(loginRequest, HttpResponse.BodyHandlers.ofString());
            if (loginResponse.statusCode() != 200) {
                LOG.warn("Admin login failed with status {}: {}", loginResponse.statusCode(), loginResponse.body());
                return;
            }

            // Extract XSRF-TOKEN cookie
            String xsrfToken = null;
            List<String> cookies = loginResponse.headers().allValues("Set-Cookie");
            for (String cookie : cookies) {
                if (cookie.contains("XSRF-TOKEN=")) {
                    xsrfToken = cookie.split("=")[1].split(";")[0];
                }
            }

            if (xsrfToken == null) {
                LOG.warn("XSRF-TOKEN cookie not found in login response.");
                return;
            }

            if (domain != null && !"default".equalsIgnoreCase(domain)) {
                HttpRequest domainRequest = HttpRequest.newBuilder()
                        .uri(URI.create(baseUrl + "/rest/security/user/domain"))
                        .header("Content-Type", "text/plain")
                        .header("X-XSRF-TOKEN", xsrfToken)
                        .PUT(HttpRequest.BodyPublishers.ofString(domain))
                        .build();
                HttpResponse<String> domainResponse = client.send(domainRequest, HttpResponse.BodyHandlers.ofString());
                LOG.info("Switched domain to [{}] at {}: status {}", domain, baseUrl, domainResponse.statusCode());
            }

            // 2. Create Plugin User via PUT /rest/internal/admin/plugin/users
            String createUserJson = String.format("""
                    [
                      {
                        "userName": "%s",
                        "password": "%s",
                        "authRoles": "ROLE_ADMIN",
                        "authenticationType": "BASIC",
                        "status": "NEW",
                        "active": true,
                        "suspended": false
                      }
                    ]
                    """, pluginUser, pluginPassword);

            HttpRequest createRequest = HttpRequest.newBuilder()
                    .uri(URI.create(baseUrl + "/rest/internal/admin/plugin/users"))
                    .header("Content-Type", "application/json")
                    .header("X-XSRF-TOKEN", xsrfToken)
                    .PUT(HttpRequest.BodyPublishers.ofString(createUserJson))
                    .build();

            HttpResponse<String> createResponse = client.send(createRequest, HttpResponse.BodyHandlers.ofString());
            if (createResponse.statusCode() == 204 || createResponse.statusCode() == 200) {
                LOG.info("Successfully bootstrapped plugin user [{}] on domain [{}] at {}", pluginUser, domain, baseUrl);
            } else {
                LOG.info("Plugin user [{}] create returned status {}: {}", pluginUser, createResponse.statusCode(), createResponse.body());
            }

        } catch (Exception e) {
            LOG.error("Failed to bootstrap plugin user [{}] at {}", pluginUser, baseUrl, e);
        }
    }

    public static void uploadPmode(String baseUrl, String pluginUser, String pluginPassword, File pmodeFile) {
        LOG.info("Uploading PMode file [{}] to {}", pmodeFile.getName(), baseUrl);

        try {
            byte[] fileBytes = Files.readAllBytes(pmodeFile.toPath());
            String boundary = "---Boundary" + UUID.randomUUID().toString();

            String header = "--" + boundary + "\r\n" +
                    "Content-Disposition: form-data; name=\"file\"; filename=\"" + pmodeFile.getName() + "\"\r\n" +
                    "Content-Type: application/xml\r\n\r\n";
            String descriptionPart = "\r\n--" + boundary + "\r\n" +
                    "Content-Disposition: form-data; name=\"description\"\r\n\r\nInitial PMode Upload\r\n" +
                    "--" + boundary + "--\r\n";

            byte[] headerBytes = header.getBytes(StandardCharsets.UTF_8);
            byte[] descriptionBytes = descriptionPart.getBytes(StandardCharsets.UTF_8);

            byte[] requestBody = new byte[headerBytes.length + fileBytes.length + descriptionBytes.length];
            System.arraycopy(headerBytes, 0, requestBody, 0, headerBytes.length);
            System.arraycopy(fileBytes, 0, requestBody, headerBytes.length, fileBytes.length);
            System.arraycopy(descriptionBytes, 0, requestBody, headerBytes.length + fileBytes.length, descriptionBytes.length);

            String authHeader = "Basic " + Base64.getEncoder().encodeToString((pluginUser + ":" + pluginPassword).getBytes(StandardCharsets.UTF_8));

            HttpClient client = HttpClient.newHttpClient();
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(baseUrl + "/ext/pmode"))
                    .header("Authorization", authHeader)
                    .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                    .POST(HttpRequest.BodyPublishers.ofByteArray(requestBody))
                    .build();

            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 200 || response.statusCode() == 204) {
                LOG.info("Successfully uploaded PMode [{}] to {}", pmodeFile.getName(), baseUrl);
            } else {
                LOG.warn("PMode upload failed to {} with status {}: {}", baseUrl, response.statusCode(), response.body());
            }

        } catch (Exception e) {
            LOG.error("Failed to upload PMode to {}", baseUrl, e);
        }
    }
}
