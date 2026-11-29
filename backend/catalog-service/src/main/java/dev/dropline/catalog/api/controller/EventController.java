package dev.dropline.catalog.api.controller;

import dev.dropline.catalog.api.dto.EventDetailDto;
import dev.dropline.catalog.api.dto.EventLayoutDto;
import dev.dropline.catalog.api.dto.EventSummaryDto;
import dev.dropline.catalog.api.exception.InvalidRequestException;
import dev.dropline.catalog.api.exception.NotFoundException;
import dev.dropline.catalog.domain.entity.EventStatus;
import dev.dropline.catalog.service.EventFilter;
import dev.dropline.catalog.service.EventService;
import io.micrometer.core.annotation.Timed;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PagedModel;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController()
@RequestMapping("/api/events")
@RequiredArgsConstructor
public class EventController {

    final EventService eventService;

    // on the controller, not the service: a cache hit never enters the @Cacheable service method, so timing
    // there would only measure misses. histogram = true publishes buckets, so Prometheus can compute the p95.
    @Timed(value = "catalog.events.list", histogram = true)
    @GetMapping()
    public PagedModel<EventSummaryDto> getEvents(
            @RequestParam(required = false) String city,
            @RequestParam(required = false) LocalDate from,
            @RequestParam(required = false) LocalDate to,
            @RequestParam(required = false) EventStatus status,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "12") @Min(1) @Max(50) int size,
            @RequestParam(defaultValue = "startsAt,asc") String sort) {
        if (from != null && to != null && to.isBefore(from)) {
            throw new InvalidRequestException("The 'to' date must not be before the 'from' date");
        }

        Instant fromInstant = from != null ? from.atStartOfDay(ZoneOffset.UTC).toInstant() : null;
        Instant toInstant =
                to != null ? to.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant() : null;

        EventFilter filter = new EventFilter(
                city, fromInstant, toInstant, status == null ? null : Set.of(status), page, size, parseSort(sort));

        return new PagedModel<>(eventService.findEvents(filter).toPage());
    }

    @Timed(value = "catalog.events.detail", histogram = true)
    @GetMapping("/{id}")
    public ResponseEntity<EventDetailDto> getEvent(@PathVariable UUID id) {
        EventDetailDto event = eventService.findDetailedEvent(id).orElseThrow(() -> new NotFoundException("Event", id));
        return ResponseEntity.ok()
                .cacheControl(CacheControl.maxAge(Duration.ofSeconds(30)).cachePublic())
                .body(event);
    }

    @GetMapping("/{id}/layout")
    public ResponseEntity<EventLayoutDto> getEventLayout(@PathVariable UUID id) {
        EventLayoutDto eventLayout = eventService.findLayout(id).orElseThrow(() -> new NotFoundException("Event", id));
        return ResponseEntity.ok()
                .cacheControl(CacheControl.maxAge(Duration.ofSeconds(300)).cachePublic())
                .body(eventLayout);
    }

    private Sort parseSort(String sort) {
        String[] parts = sort.split(",", -1);

        String property = parts[0].strip();

        Sort.Direction direction = parts.length == 2
                ? Sort.Direction.fromOptionalString(parts[1].strip())
                        .orElseThrow(() -> new InvalidRequestException("Sort direction must be 'asc' or 'desc'"))
                : Sort.Direction.ASC;

        return Sort.by(direction, property);
    }
}
