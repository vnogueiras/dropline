package dev.dropline.catalog.calendar;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import dev.dropline.catalog.domain.entity.EventStatus;
import dev.dropline.catalog.persistence.repository.EventRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

/** Plain unit test: no Spring, the repository is a Mockito mock. */
class EventTimelineIndexTest {

    private static final Instant T0 = Instant.parse("2026-12-04T18:00:00Z");

    private final EventRepository repository = mock(EventRepository.class);
    private final EventTimelineIndex index = new EventTimelineIndex(repository);

    private static EventRef event(String title, Instant startsAt) {
        return new EventRef(
                UUID.randomUUID(),
                title,
                startsAt,
                startsAt.plus(Duration.ofHours(3)),
                "Barcelona",
                EventStatus.ON_SALE);
    }

    private static Instant hoursAfterT0(int hours) {
        return T0.plus(Duration.ofHours(hours));
    }

    @Nested
    class Rebuild {

        @Test
        void loadsEveryEventFromTheRepository() {
            EventRef first = event("A", hoursAfterT0(0));
            EventRef second = event("B", hoursAfterT0(5));
            when(repository.findAllForTimeline(anyCollection())).thenReturn(List.of(second, first));

            index.rebuild();

            assertThat(index.between(T0, hoursAfterT0(24))).containsExactly(first, second); // sorted by start
        }

        @Test
        void keepsEventsThatStartAtTheSameInstantOrderedByTitle() {
            EventRef zebra = event("Zebra", T0);
            EventRef alpha = event("Alpha", T0);
            when(repository.findAllForTimeline(anyCollection())).thenReturn(List.of(zebra, alpha));

            index.rebuild();

            assertThat(index.between(T0, hoursAfterT0(1))).containsExactly(alpha, zebra);
        }

        @Test
        void replacesTheWholeIndex() {
            index.onEventChanged(null, event("Added before the rebuild", T0));
            when(repository.findAllForTimeline(anyCollection())).thenReturn(List.of());

            index.rebuild();

            assertThat(index.between(T0, hoursAfterT0(24))).isEmpty();
        }
    }

    @Nested
    class Queries {

        @Test
        void betweenIncludesFromAndExcludesTo() {
            EventRef atStart = event("at from", hoursAfterT0(0));
            EventRef inside = event("inside", hoursAfterT0(1));
            EventRef atEnd = event("at to", hoursAfterT0(2));
            List.of(atStart, inside, atEnd).forEach(e -> index.onEventChanged(null, e));

            assertThat(index.between(hoursAfterT0(0), hoursAfterT0(2))).containsExactly(atStart, inside);
        }

        @Test
        void nextIsTheFirstEventStrictlyAfter() {
            EventRef first = event("first", hoursAfterT0(0));
            EventRef second = event("second", hoursAfterT0(1));
            index.onEventChanged(null, first);
            index.onEventChanged(null, second);

            assertThat(index.next(hoursAfterT0(-1))).contains(first);
            assertThat(index.next(hoursAfterT0(0))).contains(second); // strictly after: not `first` again
            assertThat(index.next(hoursAfterT0(1))).isEmpty();
        }

        @Test
        void nextPicksTheFirstTitleWhenSeveralStartTogether() {
            index.onEventChanged(null, event("Zebra", T0));
            EventRef alpha = event("Alpha", T0);
            index.onEventChanged(null, alpha);

            assertThat(index.next(hoursAfterT0(-1))).contains(alpha);
        }
    }

    @Nested
    class OnEventChanged {

        @Test
        void addsANewEvent() {
            EventRef added = event("new", T0);

            index.onEventChanged(null, added);

            assertThat(index.between(T0, hoursAfterT0(1))).containsExactly(added);
        }

        @Test
        void addingTheSameEventTwiceKeepsOneCopy() {
            // Kafka delivers at least once: a redelivered message must not duplicate the event
            EventRef added = event("new", T0);

            index.onEventChanged(null, added);
            index.onEventChanged(null, added);

            assertThat(index.between(T0, hoursAfterT0(1))).containsExactly(added);
        }

        @Test
        void movesAnEventToItsNewStartTime() {
            EventRef before = event("moved", hoursAfterT0(0));
            index.onEventChanged(null, before);
            EventRef after = new EventRef(
                    before.id(), "moved", hoursAfterT0(5), hoursAfterT0(8), "Barcelona", EventStatus.ON_SALE);

            index.onEventChanged(before, after);

            assertThat(index.between(T0, hoursAfterT0(24))).containsExactly(after);
        }

        @Test
        void removesAnEventByIdEvenIfOtherFieldsDiffer() {
            EventRef stored = event("old title", T0);
            index.onEventChanged(null, stored);
            EventRef sameIdNewTitle =
                    new EventRef(stored.id(), "new title", T0, stored.endsAt(), "Barcelona", EventStatus.SOLD_OUT);

            index.onEventChanged(sameIdNewTitle, null);

            assertThat(index.between(T0, hoursAfterT0(1))).isEmpty();
        }

        @Test
        void removingTheOnlyEventAtAnInstantRemovesTheKey() {
            EventRef only = event("only", T0);
            EventRef later = event("later", hoursAfterT0(1));
            index.onEventChanged(null, only);
            index.onEventChanged(null, later);

            index.onEventChanged(only, null);

            // next() calls getFirst() on the list: an empty list left behind would throw here
            assertThat(index.next(hoursAfterT0(-1))).contains(later);
        }

        @Test
        void removingOneOfSeveralEventsAtAnInstantKeepsTheOthers() {
            EventRef stays = event("stays", T0);
            EventRef goes = event("goes", T0);
            index.onEventChanged(null, stays);
            index.onEventChanged(null, goes);

            index.onEventChanged(goes, null);

            assertThat(index.between(T0, hoursAfterT0(1))).containsExactly(stays);
        }

        @Test
        void removingAnUnknownEventChangesNothing() {
            EventRef stored = event("stored", T0);
            index.onEventChanged(null, stored);

            index.onEventChanged(event("never added", T0), null);
            index.onEventChanged(event("never added either", hoursAfterT0(3)), null);

            assertThat(index.between(T0, hoursAfterT0(24))).containsExactly(stored);
        }

        @Test
        void rejectsTwoNulls() {
            assertThatIllegalArgumentException().isThrownBy(() -> index.onEventChanged(null, null));
        }

        @Test
        void rejectsTwoDifferentEvents() {
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> index.onEventChanged(event("a", T0), event("b", T0)))
                    .withMessageContaining("not the same event");
        }
    }

    /**
     * 4 writers add 1,000 events each while 4 readers keep querying. Every write must survive (no lost update when two
     * writers swap at the same moment) and every read must see a consistent, sorted snapshot. Repeated, because
     * concurrency bugs are intermittent.
     */
    @RepeatedTest(5)
    void concurrentWritersAndReadersNeitherLoseUpdatesNorSeeBrokenSnapshots() throws InterruptedException {
        int writers = 4;
        int eventsPerWriter = 1_000;
        int readers = 4;
        Instant from = T0;
        Instant to = T0.plus(Duration.ofDays(365));

        List<List<EventRef>> batches = new ArrayList<>();
        for (int w = 0; w < writers; w++) {
            List<EventRef> batch = new ArrayList<>();
            for (int i = 0; i < eventsPerWriter; i++) {
                // spread over the year, with collisions: several events share the same hour
                batch.add(event("w" + w + "-" + i, T0.plus(Duration.ofHours(i % 500))));
            }
            batches.add(batch);
        }

        CountDownLatch start = new CountDownLatch(1); // everyone waits here, then all start at the same moment
        AtomicBoolean writing = new AtomicBoolean(true);
        AtomicInteger writersLeft = new AtomicInteger(writers);
        Queue<Throwable> readerErrors = new ConcurrentLinkedQueue<>();
        AtomicInteger reads = new AtomicInteger();

        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (List<EventRef> batch : batches) {
                executor.submit(() -> {
                    start.await();
                    batch.forEach(event -> index.onEventChanged(null, event));
                    if (writersLeft.decrementAndGet() == 0) {
                        writing.set(false);
                    }
                    return null;
                });
            }
            for (int r = 0; r < readers; r++) {
                executor.submit(() -> {
                    start.await();
                    do { // at least one read, even if the writers are already done (slow CI machines)
                        try {
                            List<EventRef> snapshot = index.between(from, to);
                            // a consistent snapshot is sorted by start time and has no duplicate ids
                            assertThat(snapshot).isSortedAccordingTo(Comparator.comparing(EventRef::startsAt));
                            assertThat(snapshot).extracting(EventRef::id).doesNotHaveDuplicates();
                            reads.incrementAndGet();
                        } catch (Throwable error) {
                            readerErrors.add(error);
                            return null;
                        }
                        Thread.yield(); // virtual threads: let the writers run
                    } while (writing.get());
                    return null;
                });
            }
            start.countDown();
            executor.shutdown();
            assertThat(executor.awaitTermination(30, TimeUnit.SECONDS))
                    .as("finished in time")
                    .isTrue();
        }

        assertThat(readerErrors).as("errors seen by readers").isEmpty();
        assertThat(reads.get()).as("reads done").isGreaterThanOrEqualTo(readers);

        List<EventRef> all = index.between(from, to);
        Set<UUID> expectedIds = new HashSet<>();
        batches.forEach(batch -> batch.forEach(event -> expectedIds.add(event.id())));
        assertThat(all).hasSize(writers * eventsPerWriter); // no lost updates
        assertThat(all).extracting(EventRef::id).containsExactlyInAnyOrderElementsOf(expectedIds);
    }
}
