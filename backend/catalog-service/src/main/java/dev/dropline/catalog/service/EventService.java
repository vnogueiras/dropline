package dev.dropline.catalog.service;

import dev.dropline.catalog.api.dto.EventDetailDto;
import dev.dropline.catalog.api.dto.EventLayoutDto;
import dev.dropline.catalog.api.dto.EventPageDto;
import dev.dropline.catalog.api.mapper.EventMapper;
import dev.dropline.catalog.config.CacheNames;
import dev.dropline.catalog.domain.entity.Event;
import dev.dropline.catalog.domain.entity.PriceTier;
import dev.dropline.catalog.domain.entity.Venue;
import dev.dropline.catalog.domain.layout.LayoutNode;
import dev.dropline.catalog.persistence.repository.EventRepository;
import dev.dropline.catalog.persistence.repository.EventSpecifications;
import dev.dropline.catalog.persistence.repository.SeatRepository;
import dev.dropline.catalog.persistence.repository.VenueRepository;
import dev.dropline.catalog.persistence.repository.projection.SeatView;
import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.cache.annotation.Caching;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

@Service
@RequiredArgsConstructor
public class EventService {

    private final EventRepository eventRepository;
    private final SeatRepository seatRepository;
    private final VenueRepository venueRepository;
    private final EventMapper eventMapper;
    private final JsonMapper jsonMapper;

    @Cacheable(cacheNames = CacheNames.EVENTS_LIST, key = "#filter.cacheKey()")
    public EventPageDto findEvents(EventFilter filter) {
        Specification<Event> specification =
                Specification.<Event>unrestricted().and(EventSpecifications.statusIn(filter.statuses()));

        if (filter.city() != null) {
            specification = specification.and(EventSpecifications.cityEquals(filter.city()));
        }

        // "upcoming" is applied here and not in the filter, so the cache key stays stable (see EventFilter)
        Instant from = filter.from() != null ? filter.from() : Instant.now();
        specification = specification.and(EventSpecifications.startsOnOrAfter(from));

        if (filter.to() != null) {
            specification = specification.and(EventSpecifications.startsBefore(filter.to()));
        }

        return EventPageDto.of(eventRepository.findEventSummaries(specification, mapSort(filter.pageable())));
    }

    // `unless`: Spring unwraps the Optional, so an unknown id gives null, and null can't be cached
    // (disableCachingNullValues). It also means 404s are never cached.
    @Cacheable(cacheNames = CacheNames.EVENTS_DETAIL, key = "#eventId", unless = "#result == null")
    public Optional<EventDetailDto> findDetailedEvent(UUID eventId) {
        return eventRepository.findDetailedById(eventId).map(event -> {
            Map<UUID, Long> seatCounts = seatRepository.countSeatsByTier(eventId).stream()
                    .collect(Collectors.toMap(view -> view.getTierId(), view -> view.getSeatCount()));

            List<PriceTier> tiersByPrice = event.getPriceTiers().stream()
                    .sorted(Comparator.comparingInt(PriceTier::getPriceCents))
                    .toList();

            // getFirst() throws on an empty list, so an event without tiers gets null
            String cheapestTier =
                    tiersByPrice.isEmpty() ? null : tiersByPrice.getFirst().getName();

            EventDetailDto.PriceRange priceRange = event.getPriceTiers().stream()
                    .map(PriceTier::getPriceCents)
                    .collect(Collectors.teeing(
                            Collectors.minBy(Integer::compare),
                            Collectors.maxBy(Integer::compare),
                            (lo, hi) -> new EventDetailDto.PriceRange(lo.orElse(null), hi.orElse(null))));

            List<SeatView> seats = seatRepository.findSeatsByEventId(eventId);
            long totalSeats = seats.size();

            Map<String, Long> sections = seats.stream()
                    .collect(Collectors.groupingBy(SeatView::getSectionPath, TreeMap::new, Collectors.counting()));

            return eventMapper.toDetailDto(event, seatCounts, cheapestTier, priceRange, totalSeats, sections);
        });
    }

    @Cacheable(cacheNames = CacheNames.CITIES, key = "'all'")
    public List<String> findCities() {
        return venueRepository.findDistinctCities();
    }

    public Optional<EventLayoutDto> findLayout(UUID eventId) {
        return eventRepository.findWithVenueById(eventId).map(event -> {
            Venue venue = event.getVenue();
            LayoutNode layout = jsonMapper.treeToValue(venue.getLayout(), LayoutNode.class);

            List<EventLayoutDto.SeatDto> seats = seatRepository.findSeatsByEventId(eventId).stream()
                    .map(s -> new EventLayoutDto.SeatDto(
                            s.getId(), s.getSectionPath(), s.getRowLabel(), s.getSeatNumber(), s.getTierId()))
                    .toList();

            return new EventLayoutDto(eventId, venue.getName(), layout, seats);
        });
    }

    /**
     * Drops the cached data of one event. Nothing calls this yet: the admin updates in Phase 5 will.
     * The list cache is cleared completely because we can't know which pages contain the event.
     */
    // beforeInvocation = true makes Spring use the *immediate* variants (Cache#evictIfPresent / #invalidate).
    // The default (after invocation) uses Cache#clear, which Spring Data Redis may run deferred, so the
    // list entries could still be there right after this method returns.
    @Caching(
            evict = {
                @CacheEvict(cacheNames = CacheNames.EVENTS_DETAIL, key = "#eventId", beforeInvocation = true),
                @CacheEvict(cacheNames = CacheNames.EVENTS_LIST, allEntries = true, beforeInvocation = true)
            })
    public void evictEvent(UUID eventId) {
        // the annotations do the work
    }

    private Pageable mapSort(Pageable pageable) {
        Sort sort = Sort.by(pageable.getSort().stream()
                .map(order -> new Sort.Order(order.getDirection(), order.getProperty()))
                .toList());

        return PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), sort);
    }
}
