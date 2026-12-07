package com.kopach.logistics.order.route;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

// Расчёт маршрута по GPS-точкам. Без Spring: обычный класс, который легко проверить unit-тестами.
// 1) точки сортируются по времени (трекер может прислать их не по порядку);
// 2) точка с тем же временем, что у предыдущей, — дубль, пропускаем;
// 3) расстояние — сумма отрезков между соседними точками по формуле гаверсинуса;
// 4) средняя скорость = расстояние / время между первой и последней точкой
public final class RouteCalculator {

    // Средний радиус Земли. Формула считает Землю шаром: ошибка до ~0,5%, для города это неважно
    static final double EARTH_RADIUS_KM = 6371.0;

    private RouteCalculator() {
    }

    public record GeoPoint(double lat, double lon, Instant recordedAt) {
    }

    // points — уже отсортированные точки без дублей (их и показываем в ответе)
    public record RouteSummary(double distanceKm, double durationMinutes, double avgSpeedKph, List<GeoPoint> points) {
    }

    public static RouteSummary calculate(List<GeoPoint> rawPoints) {
        List<GeoPoint> points = sortedWithoutDuplicates(rawPoints);
        if (points.size() < 2) {
            // Ноль или одна точка: машина ещё никуда не ехала (или мы этого не знаем)
            return new RouteSummary(0, 0, 0, points);
        }

        double distanceKm = 0;
        for (int i = 1; i < points.size(); i++) {
            distanceKm += haversineKm(points.get(i - 1), points.get(i));
        }

        Duration duration = Duration.between(points.get(0).recordedAt(), points.get(points.size() - 1).recordedAt());
        double hours = duration.toMillis() / 3_600_000.0;
        // После отсева дублей время больше нуля, но проверка защищает от деления на ноль
        double avgSpeedKph = hours > 0 ? distanceKm / hours : 0;

        return new RouteSummary(distanceKm, duration.toMillis() / 60_000.0, avgSpeedKph, points);
    }

    private static List<GeoPoint> sortedWithoutDuplicates(List<GeoPoint> rawPoints) {
        List<GeoPoint> sorted = new ArrayList<>(rawPoints);
        sorted.sort(Comparator.comparing(GeoPoint::recordedAt));

        List<GeoPoint> result = new ArrayList<>();
        for (GeoPoint point : sorted) {
            boolean sameTimeAsPrevious = !result.isEmpty()
                    && result.get(result.size() - 1).recordedAt().equals(point.recordedAt());
            if (!sameTimeAsPrevious) {
                result.add(point);
            }
        }
        return result;
    }

    // Расстояние по поверхности шара между двумя точками (формула гаверсинуса).
    // a — «половина хорды» в квадрате, c — центральный угол в радианах, расстояние = R * c
    static double haversineKm(GeoPoint from, GeoPoint to) {
        double dLat = Math.toRadians(to.lat() - from.lat());
        double dLon = Math.toRadians(to.lon() - from.lon());
        double lat1 = Math.toRadians(from.lat());
        double lat2 = Math.toRadians(to.lat());

        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(lat1) * Math.cos(lat2) * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
        return EARTH_RADIUS_KM * c;
    }
}
