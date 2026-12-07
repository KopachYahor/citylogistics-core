package com.kopach.logistics.order.route;

import java.time.Instant;

// Сохранённая точка в ответе на POST /locations
public record LocationResponse(Long id, Long orderId, double lat, double lon, Instant recordedAt) {

    static LocationResponse from(OrderLocation location) {
        return new LocationResponse(location.getId(), location.getOrderId(),
                location.getLat(), location.getLon(), location.getRecordedAt());
    }
}
