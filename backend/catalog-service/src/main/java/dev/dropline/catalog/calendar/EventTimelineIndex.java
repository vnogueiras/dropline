package dev.dropline.catalog.calendar;

import dev.dropline.algorithms.avl.AvlTree;
import dev.dropline.catalog.config.CacheNames;
import dev.dropline.catalog.domain.entity.EventStatus;
import dev.dropline.catalog.persistence.repository.EventRepository;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

@Component
@Slf4j
public class EventTimelineIndex {

    /** What a visitor may see: everything except drafts. An allowed set, so a future status stays out until decided. */
    private static final Set<EventStatus> VISIBLE_STATUSES =
            Collections.unmodifiableSet(EnumSet.complementOf(EnumSet.of(EventStatus.DRAFT)));

    private final AtomicReference<AvlTree<Instant, List<EventRef>>> index = new AtomicReference<>(AvlTree.empty());
    private final EventRepository eventRepository;

    public EventTimelineIndex(EventRepository eventRepository) {
        this.eventRepository = eventRepository;
    }

    /** Loads every visible event once the application has started (after Flyway and the demo seeder). */
    // evicts AFTER the swap (the default), so a request in between can't cache the old index again. Also clears entries
    // left in Redis by the previous run: Redis outlives restarts, the in-memory index doesn't
    @EventListener(ApplicationReadyEvent.class)
    @CacheEvict(cacheNames = CacheNames.CALENDAR_MONTH, allEntries = true)
    public void rebuild() {
        List<EventRef> events = eventRepository.findAllForTimeline(VISIBLE_STATUSES);

        // built in a local variable: nobody can see the tree until it is complete
        AvlTree<Instant, List<EventRef>> tree = AvlTree.empty();
        for (EventRef event : events) {
            tree = withEvent(tree, event);
        }

        // one atomic swap: readers see either the old index or the complete new one, never a half-built tree
        index.set(tree);
        log.info(
                "Event timeline index built: {} events at {} distinct start times (tree height {})",
                events.size(),
                tree.size(),
                tree.height());
    }

    /** Events with fromInclusive <= startsAt < toExclusive, in start order. Never touches the database. */
    public List<EventRef> between(Instant fromInclusive, Instant toExclusive) {
        // read the reference ONCE: all of this answer comes from one version of the index, even if a writer
        // swaps in a new tree while we are working
        AvlTree<Instant, List<EventRef>> snapshot = index.get();
        return snapshot.range(fromInclusive, toExclusive).stream()
                .flatMap(entry -> entry.getValue().stream()) // one key may hold several events (same start time)
                .toList();
    }

    /** The first event starting strictly after the instant (ties at that start time: ordered by title, then id). */
    public Optional<EventRef> next(Instant after) {
        AvlTree<Instant, List<EventRef>> snapshot = index.get();
        return snapshot.higher(after).map(res -> res.getValue().getFirst());
    }

    /**
     * Applies one change to the index: {@code oldVersion} is what the index holds now ({@code null} for a new event),
     * {@code newVersion} what it should hold ({@code null} when the event is deleted or no longer visible).
     * Phase 5 calls this from the Kafka {@code catalog-events} consumer; for now, tests do.
     */
    @CacheEvict(cacheNames = CacheNames.CALENDAR_MONTH, allEntries = true) // any month may show this event
    public void onEventChanged(EventRef oldVersion, EventRef newVersion) {
        if (oldVersion == null && newVersion == null) {
            throw new IllegalArgumentException("oldVersion and newVersion can't both be null");
        }
        if (oldVersion != null && newVersion != null && !oldVersion.id().equals(newVersion.id())) {
            throw new IllegalArgumentException("not the same event: " + oldVersion.id() + " vs " + newVersion.id());
        }
        // ONE atomic step: readers see the event before or after the change, never removed-but-not-yet-added.
        // updateAndGet may run the lambda more than once (if another writer swapped first), so it must be pure:
        // withoutEvent and withEvent only build new trees, they change nothing.
        index.updateAndGet(tree -> {
            AvlTree<Instant, List<EventRef>> result = tree;
            if (oldVersion != null) {
                result = withoutEvent(result, oldVersion);
            }
            if (newVersion != null) {
                result = withEvent(result, newVersion);
            }
            return result;
        });
    }

    // pure helpers, safe to run twice inside updateAndGet
    private static AvlTree<Instant, List<EventRef>> withEvent(AvlTree<Instant, List<EventRef>> tree, EventRef event) {
        List<EventRef> sameInstant = tree.get(event.startsAt()).orElse(List.of());
        // a NEW immutable list: the old one may be in use by a reader's snapshot.
        // An existing entry with the same id is replaced, so adding the same event twice is harmless.
        List<EventRef> updated = Stream.concat(
                        sameInstant.stream().filter(existing -> !existing.id().equals(event.id())), Stream.of(event))
                .sorted(Comparator.comparing(EventRef::title).thenComparing(EventRef::id))
                .toList();
        return tree.put(event.startsAt(), updated);
    }

    private static AvlTree<Instant, List<EventRef>> withoutEvent(
            AvlTree<Instant, List<EventRef>> tree, EventRef event) {
        // look it up at the OLD start time: that is where it is stored. Matched by id, not equals(), because the
        // stored copy may differ in other fields (title, status) from the version the caller passes in
        List<EventRef> sameInstant = tree.get(event.startsAt()).orElse(List.of());
        List<EventRef> remaining = sameInstant.stream()
                .filter(existing -> !existing.id().equals(event.id()))
                .toList();
        if (remaining.size() == sameInstant.size()) {
            return tree; // not there: nothing to change (also covers a missing key)
        }
        // an empty list is never kept: next() relies on every stored list having a first element
        return remaining.isEmpty() ? tree.remove(event.startsAt()) : tree.put(event.startsAt(), remaining);
    }
}
