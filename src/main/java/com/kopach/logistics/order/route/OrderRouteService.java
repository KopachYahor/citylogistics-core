package com.kopach.logistics.order.route;

import com.kopach.logistics.auth.entity.User;
import com.kopach.logistics.auth.repository.UserRepository;
import com.kopach.logistics.common.ConflictException;
import com.kopach.logistics.common.ForbiddenException;
import com.kopach.logistics.common.NotFoundException;
import com.kopach.logistics.order.entity.Order;
import com.kopach.logistics.order.entity.OrderStatus;
import com.kopach.logistics.order.repository.OrderRepository;
import com.kopach.logistics.order.route.RouteCalculator.GeoPoint;
import com.kopach.logistics.order.route.RouteCalculator.RouteSummary;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

// Маршрут заказа: водитель присылает GPS-точки, клиент и водитель смотрят пройденный путь
@Service
public class OrderRouteService {

    // Часы трекера могут немного спешить, но точка «из будущего» испортила бы длительность и скорость
    static final Duration MAX_CLOCK_SKEW = Duration.ofMinutes(5);

    private final OrderRepository orderRepository;
    private final UserRepository userRepository;
    private final OrderLocationRepository locationRepository;
    private final int maxPoints;
    private final Clock clock;

    // Конструкторов два, поэтому Spring явно указываем, какой использовать
    @Autowired
    public OrderRouteService(OrderRepository orderRepository,
                             UserRepository userRepository,
                             OrderLocationRepository locationRepository,
                             @Value("${orders.route.max-points:2000}") int maxPoints) {
        this(orderRepository, userRepository, locationRepository, maxPoints, Clock.systemUTC());
    }

    // Для тестов: подставить свои часы
    OrderRouteService(OrderRepository orderRepository, UserRepository userRepository,
                      OrderLocationRepository locationRepository, int maxPoints, Clock clock) {
        this.orderRepository = orderRepository;
        this.userRepository = userRepository;
        this.locationRepository = locationRepository;
        this.maxPoints = Math.max(2, maxPoints);
        this.clock = clock;
    }

    // created = false: такая точка (тот же заказ и время) уже была, вернули сохранённую
    public record AddResult(LocationResponse location, boolean created) {
    }

    // Без @Transactional: при гонке двух одинаковых точек вторая вставка упадёт на UNIQUE.
    // В PostgreSQL после ошибки транзакция «сломана», и прочитать сохранённую точку в ней
    // уже нельзя. Поэтому вставка идёт в своей короткой транзакции (save у Spring Data)
    public AddResult addLocation(Long orderId, LocationRequest request, Long userId) {
        User user = findUser(userId);
        Order order = findOrder(orderId);

        // Сначала права, потом статус: чужой водитель не должен узнать статус заказа по 403/409
        if (user.getDriverId() == null || !user.getDriverId().equals(order.getDriverId())) {
            throw new ForbiddenException("Access denied");
        }
        if (order.getStatus() != OrderStatus.IN_TRANSIT) {
            throw new ConflictException("Locations are accepted only while the order is IN_TRANSIT, current status: "
                    + order.getStatus());
        }
        if (request.recordedAt().isAfter(Instant.now(clock).plus(MAX_CLOCK_SKEW))) {
            throw new IllegalArgumentException("recordedAt: must not be in the future");
        }

        // Повтор от трекера: возвращаем уже сохранённую точку (идемпотентность)
        var existing = locationRepository.findByOrderIdAndRecordedAt(orderId, request.recordedAt());
        if (existing.isPresent()) {
            return new AddResult(LocationResponse.from(existing.get()), false);
        }
        try {
            OrderLocation saved = locationRepository.save(
                    new OrderLocation(orderId, request.lat(), request.lon(), request.recordedAt()));
            return new AddResult(LocationResponse.from(saved), true);
        } catch (DataIntegrityViolationException e) {
            // Та же точка пришла одновременно дважды: вторую остановил UNIQUE (order_id, recorded_at)
            OrderLocation sameTime = locationRepository.findByOrderIdAndRecordedAt(orderId, request.recordedAt())
                    .orElseThrow(() -> e);
            return new AddResult(LocationResponse.from(sameTime), false);
        }
    }

    // Маршрут доступен в любом статусе (и после доставки), но только владельцу и назначенному водителю
    @Transactional(readOnly = true)
    public RouteResponse getRoute(Long orderId, Long userId) {
        User user = findUser(userId);
        Order order = findOrder(orderId);

        boolean isOwner = order.getClientId().equals(user.getId());
        boolean isAssignedDriver = user.getDriverId() != null && user.getDriverId().equals(order.getDriverId());
        if (!isOwner && !isAssignedDriver) {
            throw new ForbiddenException("Access denied");
        }

        List<GeoPoint> points = locationRepository.findByOrderIdOrderByRecordedAtAsc(orderId).stream()
                .map(l -> new GeoPoint(l.getLat(), l.getLon(), l.getRecordedAt()))
                .toList();
        RouteSummary route = RouteCalculator.calculate(points);

        return new RouteResponse(
                round(route.distanceKm(), 3),
                round(route.durationMinutes(), 1),
                round(route.avgSpeedKph(), 1),
                route.points().size(),
                thinOut(route.points()).stream()
                        .map(p -> new RouteResponse.Point(p.lat(), p.lon(), p.recordedAt()))
                        .toList());
    }

    // Не больше maxPoints точек в ответе: берём их равномерно по маршруту, первая и последняя
    // остаются. Индекс i-й выбранной точки = i * (n - 1) / (maxPoints - 1)
    List<GeoPoint> thinOut(List<GeoPoint> points) {
        int n = points.size();
        if (n <= maxPoints) {
            return points;
        }
        List<GeoPoint> result = new ArrayList<>(maxPoints);
        for (int i = 0; i < maxPoints; i++) {
            result.add(points.get((int) ((long) i * (n - 1) / (maxPoints - 1))));
        }
        return result;
    }

    private static double round(double value, int digits) {
        double scale = Math.pow(10, digits);
        return Math.round(value * scale) / scale;
    }

    private User findUser(Long userId) {
        return userRepository.findById(userId).orElseThrow(() -> new NotFoundException("User not found"));
    }

    private Order findOrder(Long orderId) {
        return orderRepository.findById(orderId).orElseThrow(() -> new NotFoundException("Order not found"));
    }
}
