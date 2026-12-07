package com.kopach.logistics.order.client;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.kopach.logistics.order.client.dto.DriverDto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestClientException;

import java.net.SocketTimeoutException;
import java.time.Duration;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static com.github.tomakehurst.wiremock.stubbing.Scenario.STARTED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// WireMock — настоящий HTTP-сервер на случайном порту, который отвечает так, как мы скажем.
// Проверяем сам HTTP-вызов: адрес, заголовок, JSON, коды ответа, таймаут. Spring и Docker не нужны
class DriverServiceClientTest {

    private static final String API_KEY = "test-internal-key";

    @RegisterExtension
    static WireMockExtension driverService = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort())
            .build();

    private DriverServiceClient client;

    @BeforeEach
    void setUp() {
        client = new DriverServiceClient(driverService.baseUrl(), API_KEY,
                Duration.ofSeconds(1), Duration.ofMillis(500));
    }

    @Test
    void created_shouldReturnDriverAndSendApiKeyWithBody() {
        driverService.stubFor(post("/api/drivers").willReturn(aResponse()
                .withStatus(201)
                .withHeader("Content-Type", "application/json")
                .withBody("""
                        {"id": 42, "userId": 10, "name": "Ivan", "phone": "+375291112233", "status": "AVAILABLE"}
                        """)));

        DriverDto driver = createDriver();

        assertThat(driver.getId()).isEqualTo(42L);
        assertThat(driver.getUserId()).isEqualTo(10L);
        assertThat(driver.getStatus()).isEqualTo("AVAILABLE");
        // Без этого заголовка настоящий driver-service ответил бы 401
        driverService.verify(1, postRequestedFor(urlEqualTo("/api/drivers"))
                .withHeader("X-Internal-Api-Key", equalTo(API_KEY))
                .withRequestBody(equalToJson("""
                        {"userId": 10, "name": "Ivan", "phone": "+375291112233"}
                        """)));
    }

    @Test
    void serverErrorEveryTime_shouldThrowAfterThreeAttempts() {
        driverService.stubFor(post("/api/drivers").willReturn(aResponse().withStatus(500)));

        assertThatThrownBy(this::createDriver).isInstanceOf(HttpServerErrorException.class);
        driverService.verify(3, postRequestedFor(urlEqualTo("/api/drivers")));
    }

    @Test
    void wrongApiKey_shouldThrowUnauthorizedWithoutRetry() {
        driverService.stubFor(post("/api/drivers").willReturn(aResponse().withStatus(401)));

        assertThatThrownBy(this::createDriver).isInstanceOf(HttpClientErrorException.Unauthorized.class);
        // 4xx: повтор ничего не изменит
        driverService.verify(1, postRequestedFor(urlEqualTo("/api/drivers")));
    }

    @Test
    void slowResponseEveryTime_shouldThrowByTimeoutAfterThreeAttempts() {
        // Ответ через 2 секунды, а ждём не больше 500 мс
        driverService.stubFor(post("/api/drivers").willReturn(aResponse().withStatus(201).withFixedDelay(2000)));

        // Смотрим на причину, а не на класс обёртки: таймаут чтения ответа Spring заворачивает
        // в общий RestClientException, а не в ResourceAccessException
        assertThatThrownBy(this::createDriver)
                .isInstanceOf(RestClientException.class)
                .hasCauseInstanceOf(SocketTimeoutException.class);
        driverService.verify(3, postRequestedFor(urlEqualTo("/api/drivers")));
    }

    @Test
    void timeoutThenExistingDriver_shouldReturnIt() {
        // Главный случай: первый запрос создал водителя, но ответ не дошёл.
        // Повтор получает 200 с тем же водителем (сценарий WireMock: ответ зависит от номера запроса)
        driverService.stubFor(post("/api/drivers").inScenario("lost response").whenScenarioStateIs(STARTED)
                .willReturn(aResponse().withStatus(201).withFixedDelay(2000))
                .willSetStateTo("driver exists"));
        driverService.stubFor(post("/api/drivers").inScenario("lost response").whenScenarioStateIs("driver exists")
                .willReturn(okJson("{\"id\": 42, \"userId\": 10}")));

        assertThat(createDriver().getId()).isEqualTo(42L);
        driverService.verify(2, postRequestedFor(urlEqualTo("/api/drivers")));
    }

    private DriverDto createDriver() {
        return client.createDriver(10L, "Ivan", "+375291112233");
    }
}
