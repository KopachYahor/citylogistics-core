package com.kopach.logistics.auth.service;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.kopach.logistics.auth.client.KeycloakAdminClient;
import com.kopach.logistics.auth.dto.RegisterRequest;
import com.kopach.logistics.auth.entity.Role;
import com.kopach.logistics.auth.repository.UserRepository;
import com.kopach.logistics.common.ServiceUnavailableException;
import com.kopach.logistics.config.AbstractPostgresTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.jsonResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static com.github.tomakehurst.wiremock.stubbing.Scenario.STARTED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

// Регистрация водителя целиком: настоящие AuthService, DriverServiceClient и PostgreSQL,
// вместо driver-service — WireMock, вместо Keycloak — мок
@SpringBootTest
class DriverRegistrationRetryTest extends AbstractPostgresTest {

    private static final String EMAIL = "retry-driver@test.local";

    @RegisterExtension
    static WireMockExtension driverService = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort())
            .build();

    @DynamicPropertySource
    static void driverServiceUrl(DynamicPropertyRegistry registry) {
        registry.add("services.driver-service.url", driverService::baseUrl);
    }

    @Autowired
    private AuthService authService;
    @Autowired
    private UserRepository userRepository;
    @MockBean
    private KeycloakAdminClient keycloakAdminClient;

    @BeforeEach
    void setUp() {
        when(keycloakAdminClient.createUser(anyString(), anyString(), anyString(), any(Role.class)))
                .thenReturn("kc-retry");
    }

    @AfterEach
    void cleanUp() {
        userRepository.findByEmail(EMAIL).ifPresent(userRepository::delete);
    }

    @Test
    void firstAnswer500ThenCreated_shouldRegisterDriver() {
        driverService.stubFor(post("/api/drivers").inScenario("retry").whenScenarioStateIs(STARTED)
                .willReturn(aResponse().withStatus(500))
                .willSetStateTo("recovered"));
        driverService.stubFor(post("/api/drivers").inScenario("retry").whenScenarioStateIs("recovered")
                .willReturn(jsonResponse("{\"id\": 42, \"userId\": 1}", 201)));

        register();

        assertThat(userRepository.findByEmail(EMAIL).orElseThrow().getDriverId()).isEqualTo(42L);
        verify(keycloakAdminClient, never()).deleteUser(anyString());
    }

    @Test
    void three500InARow_shouldFailAndRollBack() {
        driverService.stubFor(post("/api/drivers").willReturn(aResponse().withStatus(500)));

        assertThatThrownBy(this::register).isInstanceOf(ServiceUnavailableException.class);

        driverService.verify(3, postRequestedFor(urlEqualTo("/api/drivers")));
        assertThat(userRepository.findByEmail(EMAIL)).isEmpty();
        verify(keycloakAdminClient).deleteUser("kc-retry");
    }

    private void register() {
        authService.register(new RegisterRequest("Ivan", EMAIL, "secret1", "+375291112233", Role.DRIVER));
    }
}
