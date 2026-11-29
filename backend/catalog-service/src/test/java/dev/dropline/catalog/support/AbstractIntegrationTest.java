package dev.dropline.catalog.support;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Base class for full-application integration tests: the real app on a random port, against the shared
 * Postgres and Redis containers, with the demo data from DemoDataSeeder (local profile).
 *
 * <p>Every subclass uses exactly this configuration, so Spring starts the application context once and
 * reuses it for all of them (context caching). Don't add per-class properties, {@code @MockitoBean}s or
 * {@code @Import}s in subclasses unless needed: each different combination starts another context.
 *
 * <ul>
 *   <li>{@link #httpGet} sends real HTTP requests with the JDK's {@link HttpClient} (Java 11)
 *   <li>MockMvc is also available ({@code @AutoConfigureMockMvc}) for tests that need a fixed host, like the
 *       OpenAPI export (its "server url" would otherwise contain the random port)
 *   <li>Hibernate statistics are on, so tests can count SQL statements (a cache hit = 0 statements)
 * </ul>
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.jpa.properties.hibernate.generate_statistics=true")
@AutoConfigureMockMvc
public abstract class AbstractIntegrationTest extends SharedContainers {

    // HTTP/1.1: the default tries an h2c upgrade first, which is noise for these tests
    private static final HttpClient HTTP =
            HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();

    @Value("${local.server.port}")
    private int port;

    @Autowired
    protected JsonMapper jsonMapper;

    protected URI uri(String path) {
        return URI.create("http://localhost:" + port + path);
    }

    /**
     * {@code GET path} over real HTTP, optionally with headers as name/value pairs:
     * {@code httpGet("/x", "Accept", "...")}. Not called {@code get}: an inherited {@code get} would hide
     * MockMvc's statically imported {@code get(...)} in subclasses.
     */
    protected HttpResponse<String> httpGet(String path, String... headers) throws IOException, InterruptedException {
        var request = HttpRequest.newBuilder(uri(path)).GET();
        if (headers.length > 0) {
            request.headers(headers);
        }
        return HTTP.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    protected JsonNode json(HttpResponse<String> response) {
        return jsonMapper.readTree(response.body());
    }
}
