package com.kopach.logistics.order.route;

import java.time.Instant;
import java.util.List;

// Ответ GET /api/orders/{id}/route.
// pointCount — сколько точек в маршруте (без дублей); points — сами точки, но не больше
// orders.route.max-points: длинный маршрут прорежается, расстояние всё равно считается по всем
public record RouteResponse(
        double distanceKm,
        double durationMinutes,
        double avgSpeedKph,
        int pointCount,
        List<Point> points) {

    public record Point(double lat, double lon, Instant recordedAt) {
    }
}
