package com.kopach.logistics.order.route;

import com.kopach.logistics.order.route.RouteCalculator.GeoPoint;
import com.kopach.logistics.order.route.RouteCalculator.RouteSummary;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class RouteCalculatorTest {

    private static final Instant T0 = Instant.parse("2026-12-06T10:00:00Z");

    @Test
    void haversine_oneDegreeOfLatitude_isPiTimesRadiusDividedBy180() {
        // Вдоль меридиана формула должна дать ровно длину дуги: π * 6371 / 180 ≈ 111,195 км
        double km = RouteCalculator.haversineKm(point(53.0, 23.0, 0), point(54.0, 23.0, 0));

        assertThat(km).isCloseTo(Math.PI * 6371 / 180, within(1e-9));
    }

    @Test
    void haversine_grodnoToMinsk_isAbout248Km() {
        double km = RouteCalculator.haversineKm(point(53.6694, 23.8131, 0), point(53.9045, 27.5615, 0));

        assertThat(km).isCloseTo(247.6, within(0.1));
    }

    @Test
    void normalRoute_shouldSumSegmentsAndComputeAverageSpeed() {
        // Два отрезка: ≈1,2923 км и ≈1,7234 км, всего ≈3,0157 км за 6 минут
        RouteSummary route = RouteCalculator.calculate(List.of(
                point(53.68, 23.83, 0),
                point(53.69, 23.84, 3),
                point(53.70, 23.86, 6)));

        assertThat(route.distanceKm()).isCloseTo(3.0157, within(0.001));
        assertThat(route.durationMinutes()).isEqualTo(6.0);
        assertThat(route.avgSpeedKph()).isCloseTo(3.0157 / 0.1, within(0.01)); // 6 минут = 0,1 часа
        assertThat(route.points()).hasSize(3);
    }

    @Test
    void duplicateTimestamp_shouldBeSkipped() {
        // Трекер прислал ту же точку дважды: расстояние не должно удвоиться
        RouteSummary route = RouteCalculator.calculate(List.of(
                point(53.68, 23.83, 0),
                point(53.69, 23.84, 3),
                point(53.69, 23.84, 3)));

        assertThat(route.points()).hasSize(2);
        assertThat(route.distanceKm()).isCloseTo(1.2923, within(0.001));
    }

    @Test
    void unorderedPoints_shouldBeSortedByTime() {
        RouteSummary ordered = RouteCalculator.calculate(List.of(
                point(53.68, 23.83, 0), point(53.69, 23.84, 3), point(53.70, 23.86, 6)));
        RouteSummary shuffled = RouteCalculator.calculate(List.of(
                point(53.70, 23.86, 6), point(53.68, 23.83, 0), point(53.69, 23.84, 3)));

        assertThat(shuffled.distanceKm()).isEqualTo(ordered.distanceKm());
        assertThat(shuffled.points()).extracting(GeoPoint::recordedAt)
                .containsExactly(T0, T0.plusSeconds(180), T0.plusSeconds(360));
    }

    @Test
    void singlePoint_shouldGiveZeros() {
        RouteSummary route = RouteCalculator.calculate(List.of(point(53.68, 23.83, 0)));

        assertThat(route.distanceKm()).isZero();
        assertThat(route.durationMinutes()).isZero();
        assertThat(route.avgSpeedKph()).isZero();
        assertThat(route.points()).hasSize(1);
    }

    @Test
    void emptyList_shouldGiveZeros() {
        RouteSummary route = RouteCalculator.calculate(List.of());

        assertThat(route.distanceKm()).isZero();
        assertThat(route.avgSpeedKph()).isZero();
        assertThat(route.points()).isEmpty();
    }

    private GeoPoint point(double lat, double lon, int minutesFromStart) {
        return new GeoPoint(lat, lon, T0.plusSeconds(minutesFromStart * 60L));
    }
}
