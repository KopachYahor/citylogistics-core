package com.kopach.logistics.order.route;

import com.kopach.logistics.auth.entity.Role;
import com.kopach.logistics.auth.entity.User;
import com.kopach.logistics.auth.repository.UserRepository;
import com.kopach.logistics.config.AbstractPostgresTest;
import com.kopach.logistics.config.TestJwts;
import com.kopach.logistics.order.entity.Order;
import com.kopach.logistics.order.entity.OrderStatus;
import com.kopach.logistics.order.repository.OrderRepository;
import com.kopach.logistics.outbox.OutboxEventRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class OrderRouteControllerTest extends AbstractPostgresTest {

    // Свой водитель заказа и чужой водитель (id водителей из driver-service)
    private static final long DRIVER_ID = 7L;
    private static final long OTHER_DRIVER_ID = 8L;

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private OrderRepository orderRepository;
    @Autowired
    private OrderLocationRepository locationRepository;
    @Autowired
    private OutboxEventRepository outboxRepository;

    // Строка токена -> готовый Jwt (см. TestJwts), подпись не проверяется
    @MockBean
    private JwtDecoder jwtDecoder;

    private Long inTransitOrderId;
    private Long acceptedOrderId;

    @BeforeEach
    void setUp() {
        cleanUp();
        User owner = user("owner@test.local", Role.CLIENT, null, "token-owner");
        user("stranger@test.local", Role.CLIENT, null, "token-stranger");
        user("driver@test.local", Role.DRIVER, DRIVER_ID, "token-driver");
        user("other-driver@test.local", Role.DRIVER, OTHER_DRIVER_ID, "token-other-driver");

        inTransitOrderId = order(owner, OrderStatus.IN_TRANSIT);
        acceptedOrderId = order(owner, OrderStatus.ACCEPTED);
    }

    // Точки ссылаются на заказы: убираем их за собой, иначе другие тесты не смогут удалить заказы
    @AfterEach
    void cleanUp() {
        locationRepository.deleteAll();
        outboxRepository.deleteAll();
        orderRepository.deleteAll();
        userRepository.deleteAll();
    }

    // ---------- POST /api/orders/{id}/locations ----------

    @Test
    void assignedDriver_canSendPoint_andRepeatIsIdempotent() throws Exception {
        sendPoint("token-driver", inTransitOrderId, 53.68, 23.83, "2026-12-06T10:15:00Z")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.lat").value(53.68))
                .andExpect(jsonPath("$.recordedAt").value("2026-12-06T10:15:00Z"));

        // Тот же заказ и время — повтор от трекера: 200, вторая строка в базу не попадает
        sendPoint("token-driver", inTransitOrderId, 53.68, 23.83, "2026-12-06T10:15:00Z")
                .andExpect(status().isOk());
        assertThat(locationRepository.count()).isEqualTo(1);
    }

    @Test
    void otherDriver_shouldGet403() throws Exception {
        sendPoint("token-other-driver", inTransitOrderId, 53.68, 23.83, "2026-12-06T10:15:00Z")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("Access denied"));
    }

    @Test
    void orderNotInTransit_shouldGet409() throws Exception {
        sendPoint("token-driver", acceptedOrderId, 53.68, 23.83, "2026-12-06T10:15:00Z")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value(
                        "Locations are accepted only while the order is IN_TRANSIT, current status: ACCEPTED"));
    }

    @Test
    void client_cannotSendPoints() throws Exception {
        // Роль проверяет SecurityConfig ещё до сервиса
        sendPoint("token-owner", inTransitOrderId, 53.68, 23.83, "2026-12-06T10:15:00Z")
                .andExpect(status().isForbidden());
    }

    @Test
    void unknownOrder_shouldGet404() throws Exception {
        sendPoint("token-driver", 999_999L, 53.68, 23.83, "2026-12-06T10:15:00Z")
                .andExpect(status().isNotFound());
    }

    @Test
    void invalidCoordinatesOrMissingTime_shouldGet400() throws Exception {
        sendPoint("token-driver", inTransitOrderId, 91.0, 23.83, "2026-12-06T10:15:00Z")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value(org.hamcrest.Matchers.startsWith("lat:")));
        sendPoint("token-driver", inTransitOrderId, 53.68, -181.0, "2026-12-06T10:15:00Z")
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/orders/{id}/locations", inTransitOrderId)
                        .header("Authorization", "Bearer token-driver")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"lat\":53.68,\"lon\":23.83}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value(org.hamcrest.Matchers.startsWith("recordedAt:")));
    }

    @Test
    void validationErrors_shouldBeInEnglishEvenForRussianBrowser() throws Exception {
        // Браузер шлёт Accept-Language: ru, но язык API зафиксирован (spring.web.locale-resolver: fixed)
        mockMvc.perform(post("/api/orders/{id}/locations", inTransitOrderId)
                        .header("Authorization", "Bearer token-driver")
                        .header("Accept-Language", "ru-RU,ru;q=0.9")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"lat\":95,\"lon\":23.83,\"recordedAt\":\"2026-12-06T10:15:00Z\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("lat: must be less than or equal to 90.0"));
    }

    @Test
    void pointFromTheFuture_shouldGet400() throws Exception {
        String inOneHour = Instant.now().plusSeconds(3600).toString();

        sendPoint("token-driver", inTransitOrderId, 53.68, 23.83, inOneHour)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("recordedAt: must not be in the future"));
    }

    // ---------- GET /api/orders/{id}/route ----------

    @Test
    void owner_seesRouteOfOwnOrder() throws Exception {
        sendPoint("token-driver", inTransitOrderId, 53.68, 23.83, "2026-12-06T10:00:00Z").andExpect(status().isCreated());
        sendPoint("token-driver", inTransitOrderId, 53.69, 23.84, "2026-12-06T10:03:00Z").andExpect(status().isCreated());
        sendPoint("token-driver", inTransitOrderId, 53.70, 23.86, "2026-12-06T10:06:00Z").andExpect(status().isCreated());

        // ≈3,016 км за 6 минут — те же числа, что в RouteCalculatorTest
        getRoute("token-owner", inTransitOrderId)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.distanceKm").value(3.016))
                .andExpect(jsonPath("$.durationMinutes").value(6.0))
                .andExpect(jsonPath("$.avgSpeedKph").value(30.2))
                .andExpect(jsonPath("$.pointCount").value(3))
                .andExpect(jsonPath("$.points[0].recordedAt").value("2026-12-06T10:00:00Z"));
    }

    @Test
    void assignedDriver_seesRoute() throws Exception {
        getRoute("token-driver", inTransitOrderId).andExpect(status().isOk());
    }

    @Test
    void otherClient_cannotSeeRoute() throws Exception {
        getRoute("token-stranger", inTransitOrderId)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("Access denied"));
    }

    @Test
    void otherDriver_cannotSeeRoute() throws Exception {
        getRoute("token-other-driver", inTransitOrderId).andExpect(status().isForbidden());
    }

    @Test
    void lessThanTwoPoints_shouldGiveZeros() throws Exception {
        sendPoint("token-driver", inTransitOrderId, 53.68, 23.83, "2026-12-06T10:00:00Z").andExpect(status().isCreated());

        getRoute("token-owner", inTransitOrderId)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.distanceKm").value(0.0))
                .andExpect(jsonPath("$.avgSpeedKph").value(0.0))
                .andExpect(jsonPath("$.pointCount").value(1));
    }

    private ResultActions sendPoint(String token, Long orderId, double lat, double lon, String recordedAt) throws Exception {
        return mockMvc.perform(post("/api/orders/{id}/locations", orderId)
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"lat\":" + lat + ",\"lon\":" + lon + ",\"recordedAt\":\"" + recordedAt + "\"}"));
    }

    private ResultActions getRoute(String token, Long orderId) throws Exception {
        return mockMvc.perform(get("/api/orders/{id}/route", orderId).header("Authorization", "Bearer " + token));
    }

    private User user(String email, Role role, Long driverId, String token) {
        User user = new User(email, "kc-" + email, role, LocalDateTime.now());
        user.setDriverId(driverId);
        userRepository.save(user);
        when(jwtDecoder.decode(token)).thenReturn(TestJwts.keycloakJwt("kc-" + email, role.name()));
        return user;
    }

    private Long order(User client, OrderStatus status) {
        Order order = new Order();
        order.setClientId(client.getId());
        order.setDriverId(DRIVER_ID);
        order.setStatus(status);
        order.setFromAddress("Гродно, ул. Ожешко, 22");
        order.setToAddress("Гродно, пр. Клецкова, 5");
        order.setPrice(BigDecimal.valueOf(300));
        order.setCreatedAt(LocalDateTime.now());
        order.setUpdatedAt(LocalDateTime.now());
        return orderRepository.save(order).getId();
    }
}
