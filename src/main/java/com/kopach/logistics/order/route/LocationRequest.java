package com.kopach.logistics.order.route;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;

// Тело POST /api/orders/{id}/locations: { "lat": 53.68, "lon": 23.83, "recordedAt": "2026-12-06T10:15:00Z" }.
// Double, а не double: иначе пропущенное поле молча стало бы 0, а не ошибкой валидации.
// recordedAt принимает и смещение (+03:00) — Instant всё равно хранит один и тот же момент
public record LocationRequest(
        @NotNull @DecimalMin("-90.0") @DecimalMax("90.0") Double lat,
        @NotNull @DecimalMin("-180.0") @DecimalMax("180.0") Double lon,
        @NotNull Instant recordedAt) {
}
