package dev.dropline.catalog.api;

import static org.assertj.core.api.Assertions.assertThat;

import dev.dropline.catalog.support.AbstractIntegrationTest;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.skyscreamer.jsonassert.JSONAssert;
import org.skyscreamer.jsonassert.JSONCompareMode;
import tools.jackson.databind.JsonNode;

/**
 * The event API over real HTTP, against Postgres + Redis, with the demo data from DemoDataSeeder:
 * 3 cities × 4 events, of which 3 per city are visible by default (ON_SALE / PUBLISHED) and 1 is SOLD_OUT.
 */
class EventApiIT extends AbstractIntegrationTest {

    private static final int VISIBLE_EVENTS = 9;

    @Test
    void shouldListUpcomingEventsWithPageMetadata() throws Exception {
        var response = httpGet("/api/events");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("Content-Type"))
                .hasValueSatisfying(type -> assertThat(type).startsWith("application/json"));

        // text block (Java 15) + lenient compare: only these fields are checked, extra fields are fine
        JSONAssert.assertEquals("""
                {
                  "page": { "size": 12, "number": 0, "totalElements": %d, "totalPages": 1 }
                }
                """.formatted(VISIBLE_EVENTS), response.body(), JSONCompareMode.LENIENT);

        var events = json(response).path("content");
        assertThat(events.size()).isEqualTo(VISIBLE_EVENTS);
        assertThat(events.valueStream().map(event -> event.path("status").asString()))
                .containsOnly("ON_SALE", "PUBLISHED");
    }

    @Test
    void shouldIncludeTheCheapestPriceAndSaleDate() throws Exception {
        var events = json(httpGet("/api/events")).path("content");

        // every seeded event has VIP 120.00, Premium 85.00 and Standard 50.00 EUR; sales open 30 days before
        assertThat(events.valueStream().map(event -> event.path("minPriceCents").asInt()))
                .containsOnly(5000);
        assertThat(events.valueStream().map(event -> event.path("currency").asString()))
                .containsOnly("EUR");
        events.forEach(event -> assertThat(
                        Instant.parse(event.path("saleStartsAt").asString()))
                .isEqualTo(Instant.parse(event.path("startsAt").asString()).minus(Duration.ofDays(30))));
    }

    @Test
    void shouldSortByStartDateByDefault() throws Exception {
        var startDates = new ArrayList<String>();
        json(httpGet("/api/events"))
                .path("content")
                .forEach(event -> startDates.add(event.path("startsAt").asString()));

        // ISO-8601 instants in UTC sort correctly as strings
        assertThat(startDates).isSorted();
    }

    @Test
    void shouldFilterByCity() throws Exception {
        var body = json(httpGet("/api/events?city=Barcelona"));

        assertThat(body.path("page").path("totalElements").asInt()).isEqualTo(3);
        assertThat(body.path("content")
                        .valueStream()
                        .map(event -> event.path("city").asString()))
                .containsOnly("Barcelona");
    }

    @Test
    void shouldFilterByStatus() throws Exception {
        var body = json(httpGet("/api/events?status=SOLD_OUT"));

        assertThat(body.path("content")
                        .valueStream()
                        .map(event -> event.path("title").asString()))
                .containsExactlyInAnyOrder("Indie Sessions", "Rock Arena", "Underground Sessions");
    }

    @Test
    void shouldPaginate() throws Exception {
        var secondPage = json(httpGet("/api/events?size=4&page=1"));
        var lastPage = json(httpGet("/api/events?size=4&page=2"));

        JSONAssert.assertEquals("""
                { "page": { "size": 4, "number": 1, "totalElements": 9, "totalPages": 3 } }
                """, secondPage.toString(), JSONCompareMode.LENIENT);
        assertThat(secondPage.path("content").size()).isEqualTo(4);
        assertThat(lastPage.path("content").size()).isEqualTo(1);
    }

    @Test
    void shouldReturnEventDetail() throws Exception {
        var summary = firstEvent();

        var response = httpGet("/api/events/" + summary.path("id").asString());

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("Cache-Control")).hasValue("max-age=30, public");

        var detail = json(response);
        assertThat(detail.path("title").asString())
                .isEqualTo(summary.path("title").asString());
        assertThat(detail.path("venue").path("city").asString())
                .isEqualTo(summary.path("city").asString());
        assertThat(detail.path("priceTiers").size()).isPositive();
        assertThat(detail.path("totalSeats").asLong()).isPositive();
    }

    @Test
    void shouldReturn404ProblemForUnknownEvent() throws Exception {
        var id = UUID.randomUUID();

        var response = httpGet("/api/events/" + id);

        assertThat(response.statusCode()).isEqualTo(404);
        assertThat(response.headers().firstValue("Content-Type")).hasValue("application/problem+json");
        JSONAssert.assertEquals("""
                {
                  "type": "https://dropline.dev/problems/event-not-found",
                  "title": "Event Not Found",
                  "status": 404,
                  "resource": "Event",
                  "resourceId": "%s",
                  "instance": "/api/events/%s"
                }
                """.formatted(id, id), response.body(), JSONCompareMode.LENIENT);
    }

    @Test
    void shouldReturn400ProblemForInvalidPageSize() throws Exception {
        var response = httpGet("/api/events?size=500");

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(response.headers().firstValue("Content-Type")).hasValue("application/problem+json");
        JSONAssert.assertEquals("""
                {
                  "type": "https://dropline.dev/problems/validation-failed",
                  "status": 400,
                  "errors": [ { "field": "size" } ]
                }
                """, response.body(), JSONCompareMode.LENIENT);
    }

    @Test
    void shouldListCities() throws Exception {
        var cities = json(httpGet("/api/cities"));

        assertThat(cities.valueStream().map(JsonNode::asString)).contains("Amsterdam", "Barcelona", "Budapest");
    }

    @Test
    void shouldAnswerTheHealthEndpoint() throws Exception {
        var response = httpGet("/api/health");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("running");
    }

    private JsonNode firstEvent() throws Exception {
        return json(httpGet("/api/events?size=1")).path("content").get(0);
    }
}
