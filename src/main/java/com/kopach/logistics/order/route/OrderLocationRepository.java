package com.kopach.logistics.order.route;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface OrderLocationRepository extends JpaRepository<OrderLocation, Long> {

    // Использует индекс UNIQUE (order_id, recorded_at)
    List<OrderLocation> findByOrderIdOrderByRecordedAtAsc(Long orderId);

    // Повтор той же точки: возвращаем уже сохранённую
    Optional<OrderLocation> findByOrderIdAndRecordedAt(Long orderId, Instant recordedAt);
}
