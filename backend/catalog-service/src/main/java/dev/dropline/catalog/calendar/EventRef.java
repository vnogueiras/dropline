package dev.dropline.catalog.calendar;

import dev.dropline.catalog.domain.entity.EventStatus;
import java.time.Instant;
import java.util.UUID;

public record EventRef(UUID id, String title, Instant startsAt, Instant endsAt, String city, EventStatus status) {}
