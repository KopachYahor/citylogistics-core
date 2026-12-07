package com.kopach.logistics.order.client;

import com.kopach.logistics.order.client.dto.CreateDriverServiceRequest;
import com.kopach.logistics.order.client.dto.DriverDto;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.io.IOException;
import java.time.Duration;

@Component
public class DriverServiceClient {

    private static final Logger log = LoggerFactory.getLogger(DriverServiceClient.class);

    // Проверяется в driver-service (InternalApiKeyFilter)
    private static final String API_KEY_HEADER = "X-Internal-Api-Key";

    // Паузы перед второй и третьей попыткой: даём driver-service время прийти в себя
    private static final long[] RETRY_PAUSES_MS = {200, 400};

    private final RestClient restClient;

    // Без таймаутов зависший driver-service держал бы поток запроса бесконечно.
    // Значения — в application.yml; тест таймаута ставит маленькие, чтобы не ждать
    public DriverServiceClient(@Value("${services.driver-service.url}") String baseUrl,
                               @Value("${services.driver-service.api-key}") String apiKey,
                               @Value("${services.driver-service.connect-timeout}") Duration connectTimeout,
                               @Value("${services.driver-service.read-timeout}") Duration readTimeout) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(connectTimeout);
        requestFactory.setReadTimeout(readTimeout);

        this.restClient = RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(requestFactory)
                .defaultHeader(API_KEY_HEADER, apiKey)
                .build();
        log.info("DriverServiceClient configured with base URL: {}", baseUrl);
    }

    // До трёх попыток. Повторять POST можно только потому, что driver-service идемпотентен по userId:
    // если первый запрос всё-таки создал водителя, повтор вернёт его же, а не второго
    public DriverDto createDriver(Long userId, String name, String phone) {
        CreateDriverServiceRequest request = new CreateDriverServiceRequest(userId, name, phone);
        log.info("Creating driver in driver-service: userId={}, name={}", userId, name);

        for (int attempt = 0; ; attempt++) {
            try {
                return send(request);
            } catch (RestClientException e) {
                boolean noAttemptsLeft = attempt == RETRY_PAUSES_MS.length;
                if (noAttemptsLeft || !isTemporary(e)) {
                    throw e;
                }
                log.warn("Attempt {} to create driver for userId={} failed, retrying: {}",
                        attempt + 1, userId, e.toString());
                pause(RETRY_PAUSES_MS[attempt], e);
            }
        }
    }

    // Временный сбой: 5xx или ошибка сети (таймаут, отказ соединения). 4xx не повторяем: тот же
    // запрос получит тот же отказ. Смотрим на причину, а не на класс обёртки: таймаут чтения
    // Spring заворачивает в общий RestClientException, а не в ResourceAccessException
    private static boolean isTemporary(RestClientException e) {
        return e instanceof HttpServerErrorException || e.getCause() instanceof IOException;
    }

    private static void pause(long millis, RestClientException lastError) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            // Приложение останавливается: не ждём дальше и возвращаем потоку флаг прерывания
            Thread.currentThread().interrupt();
            throw lastError;
        }
    }

    private DriverDto send(CreateDriverServiceRequest request) {
        return restClient.post()
                .uri("/api/drivers")
                .body(request)
                .retrieve()
                .body(DriverDto.class);
    }
}