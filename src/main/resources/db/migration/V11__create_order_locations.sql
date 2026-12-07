-- GPS-точки заказа: их присылает назначенный водитель, пока заказ IN_TRANSIT.
-- По ним GET /api/orders/{id}/route считает пройденное расстояние и среднюю скорость.
-- recorded_at — момент времени (Instant в Java), поэтому TIMESTAMPTZ: трекеры могут
-- присылать время с разными часовыми поясами, а храним мы однозначный момент.
CREATE TABLE order_locations (
    id          BIGSERIAL        PRIMARY KEY,
    order_id    BIGINT           NOT NULL REFERENCES orders(id),
    lat         DOUBLE PRECISION NOT NULL,
    lon         DOUBLE PRECISION NOT NULL,
    recorded_at TIMESTAMPTZ      NOT NULL,
    -- Одна точка на момент времени: повтор от трекера не попадёт в таблицу второй раз.
    -- Индекс этого ограничения ускоряет и выборку маршрута (order_id = ? ORDER BY recorded_at)
    CONSTRAINT uk_order_locations_order_time UNIQUE (order_id, recorded_at)
);
