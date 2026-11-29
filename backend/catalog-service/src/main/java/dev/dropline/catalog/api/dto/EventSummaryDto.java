package dev.dropline.catalog.api.dto;

import dev.dropline.catalog.domain.entity.EventStatus;
import java.time.Instant;
import java.util.UUID;

/**
 * One event in the list.
 *
 * @param saleStartsAt when tickets go on sale, for the "Sale starts …" badge; {@code null} if not planned yet
 * @param minPriceCents the cheapest tier, for "from €39"; {@code null} when the event has no price tiers yet
 * @param currency currency of the prices (ISO 4217); {@code null} when there are no price tiers
 */
public record EventSummaryDto(
        UUID id,
        String title,
        String imageUrl,
        Instant startsAt,
        EventStatus status,
        String venueName,
        String city,
        Instant saleStartsAt,
        Integer minPriceCents,
        String currency) {}
