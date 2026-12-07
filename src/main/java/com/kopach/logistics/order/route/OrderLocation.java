package com.kopach.logistics.order.route;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

// GPS-точка заказа (таблица order_locations, миграция V11)
@Entity
@Table(name = "order_locations")
public class OrderLocation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // Просто id, без связи @ManyToOne: точке не нужен весь заказ, а лишняя связь — лишние запросы
    @Column(name = "order_id", nullable = false)
    private Long orderId;

    @Column(nullable = false)
    private double lat;

    @Column(nullable = false)
    private double lon;

    // Instant — точный момент без часового пояса, в базе TIMESTAMPTZ
    @Column(name = "recorded_at", nullable = false)
    private Instant recordedAt;

    protected OrderLocation() {
        // для JPA
    }

    public OrderLocation(Long orderId, double lat, double lon, Instant recordedAt) {
        this.orderId = orderId;
        this.lat = lat;
        this.lon = lon;
        this.recordedAt = recordedAt;
    }

    public Long getId() { return id; }
    public Long getOrderId() { return orderId; }
    public double getLat() { return lat; }
    public double getLon() { return lon; }
    public Instant getRecordedAt() { return recordedAt; }
}
