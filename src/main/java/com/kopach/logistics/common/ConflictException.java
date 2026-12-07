package com.kopach.logistics.common;

// 409 Conflict: запрос правильный, но не подходит к текущему состоянию данных
// (например, точку маршрута прислали, а заказ уже не в пути)
public class ConflictException extends RuntimeException {

    public ConflictException(String message) {
        super(message);
    }
}
