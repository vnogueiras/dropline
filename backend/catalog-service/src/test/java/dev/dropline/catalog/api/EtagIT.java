package dev.dropline.catalog.api;

import static org.assertj.core.api.Assertions.assertThat;

import dev.dropline.catalog.support.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;

/**
 * HTTP caching (P1-07, ShallowEtagHeaderFilter) with the plain JDK HttpClient (Java 11): read the ETag,
 * send it back in If-None-Match, get 304 Not Modified with no body. No Spring test helpers, to show the
 * low-level flow a browser goes through.
 */
class EtagIT extends AbstractIntegrationTest {

    @Test
    void shouldAnswer304WhenTheEtagMatches() throws Exception {
        var path = "/api/events/" + firstEventId();

        var first = httpGet(path);
        var etag = first.headers().firstValue("ETag");

        assertThat(first.statusCode()).isEqualTo(200);
        assertThat(etag).isPresent();

        var second = httpGet(path, "If-None-Match", etag.orElseThrow());

        assertThat(second.statusCode()).isEqualTo(304);
        assertThat(second.body()).isEmpty();
        assertThat(second.headers().firstValue("ETag")).isEqualTo(etag);
    }

    @Test
    void shouldAnswer200WhenTheEtagDoesNotMatch() throws Exception {
        var response = httpGet("/api/events/" + firstEventId(), "If-None-Match", "\"stale\"");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).isNotEmpty();
    }

    @Test
    void shouldSendTheSameEtagForTheSameContent() throws Exception {
        var path = "/api/events/" + firstEventId();

        assertThat(httpGet(path).headers().firstValue("ETag"))
                .isEqualTo(httpGet(path).headers().firstValue("ETag"));
    }

    private String firstEventId() throws Exception {
        return json(httpGet("/api/events?size=1"))
                .path("content")
                .get(0)
                .path("id")
                .asString();
    }
}
