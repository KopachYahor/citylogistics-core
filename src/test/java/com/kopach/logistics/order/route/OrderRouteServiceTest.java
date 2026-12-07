package com.kopach.logistics.order.route;

import com.kopach.logistics.order.route.RouteCalculator.GeoPoint;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

class OrderRouteServiceTest {

    // Репозитории для прореживания не нужны; не больше 5 точек в ответе
    private final OrderRouteService service = new OrderRouteService(null, null, null, 5, Clock.systemUTC());

    @Test
    void longRoute_shouldBeThinnedOutKeepingFirstAndLast() {
        List<GeoPoint> points = IntStream.range(0, 101)
                .mapToObj(i -> new GeoPoint(53.0 + i * 0.001, 23.0, Instant.EPOCH.plusSeconds(i)))
                .toList();

        List<GeoPoint> thinned = service.thinOut(points);

        assertThat(thinned).hasSize(5);
        // равномерно: индексы 0, 25, 50, 75, 100
        assertThat(thinned).extracting(p -> p.recordedAt().getEpochSecond()).containsExactly(0L, 25L, 50L, 75L, 100L);
    }

    @Test
    void shortRoute_shouldStayAsIs() {
        List<GeoPoint> points = List.of(
                new GeoPoint(53.0, 23.0, Instant.EPOCH),
                new GeoPoint(53.1, 23.0, Instant.EPOCH.plusSeconds(60)));

        assertThat(service.thinOut(points)).isSameAs(points);
    }
}
