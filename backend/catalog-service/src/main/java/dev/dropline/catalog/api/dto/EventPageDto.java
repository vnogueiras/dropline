package dev.dropline.catalog.api.dto;

import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

/**
 * One page of the event list, in a form that can be cached as JSON.
 *
 * <p>{@link Page}/{@link PageImpl} can be written to JSON but not read back (no suitable constructor), so a
 * cached {@code Page} would fail on the first cache hit. The controller turns this back into a {@code Page}
 * for the response, so the API's JSON shape ({@code PagedModel}) doesn't change.
 */
public record EventPageDto(List<EventSummaryDto> content, int page, int size, long totalElements) {

    public EventPageDto {
        content = List.copyOf(content);
    }

    public static EventPageDto of(Page<EventSummaryDto> page) {
        return new EventPageDto(page.getContent(), page.getNumber(), page.getSize(), page.getTotalElements());
    }

    // not a getter (no "get" prefix), so Jackson doesn't serialize it
    public Page<EventSummaryDto> toPage() {
        return new PageImpl<>(content, PageRequest.of(page, size), totalElements);
    }
}
