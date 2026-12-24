package com.optiroute.backend.service;

import com.optiroute.backend.dto.request.LoginRequest;
import com.optiroute.backend.entity.User;
import com.optiroute.backend.entity.driver.Driver;
import com.optiroute.backend.repository.UserRepository;
import com.optiroute.backend.repository.driver.DriverRepository;
import com.optiroute.backend.security.JwtService;
import com.optiroute.backend.type.UserRole;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class AuthServiceTest {
    private final UserRepository users = mock(UserRepository.class);
    private final DriverRepository drivers = mock(DriverRepository.class);
    private final PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);
    private final JwtService jwtService = mock(JwtService.class);
    private AuthService service;

    @BeforeEach
    void setUp() {
        when(passwordEncoder.encode("unknown-user-password")).thenReturn("dummy-hash");
        service = new AuthService(users, drivers, passwordEncoder, jwtService);
    }

    @Test
    void authenticatesAnOperatorByLoginAndReturnsItsRole() {
        User operator = user(1L, "operator", "encoded-password", UserRole.OPERATOR);
        when(users.findByLogin("operator")).thenReturn(Optional.of(operator));
        when(passwordEncoder.matches("correct-password", "encoded-password")).thenReturn(true);
        when(jwtService.generateToken("operator", UserRole.OPERATOR)).thenReturn("signed-token");

        var response = service.login(request(" operator ", "correct-password"));

        assertEquals("signed-token", response.getToken());
        assertEquals(UserRole.OPERATOR, response.getRole());
        verifyNoInteractions(drivers);
    }

    @Test
    void rejectsDriverWithoutConfiguredPasswordEvenIfDummyPasswordMatches() {
        User driverAccount = user(2L, "driver", null, UserRole.DRIVER);
        when(users.findByLogin("driver")).thenReturn(Optional.of(driverAccount));
        when(passwordEncoder.matches("unknown-user-password", "dummy-hash")).thenReturn(true);

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> service.login(request("driver", "unknown-user-password")));

        assertEquals(HttpStatus.UNAUTHORIZED, exception.getStatusCode());
        verifyNoInteractions(jwtService);
    }

    @Test
    void rejectsInactiveDrivers() {
        User driverAccount = user(3L, "driver", "encoded-password", UserRole.DRIVER);
        Driver inactiveDriver = new Driver();
        inactiveDriver.setIsActive(false);
        when(users.findByLogin("driver")).thenReturn(Optional.of(driverAccount));
        when(passwordEncoder.matches("correct-password", "encoded-password")).thenReturn(true);
        when(drivers.findByUserId(3L)).thenReturn(Optional.of(inactiveDriver));

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> service.login(request("driver", "correct-password")));

        assertEquals(HttpStatus.UNAUTHORIZED, exception.getStatusCode());
        verifyNoInteractions(jwtService);
    }

    private static User user(Long id, String login, String password, UserRole role) {
        User user = new User();
        user.setId(id);
        user.setLogin(login);
        user.setPassword(password);
        user.setRole(role);
        return user;
    }

    private static LoginRequest request(String login, String password) {
        LoginRequest request = new LoginRequest();
        request.setLogin(login);
        request.setPassword(password);
        return request;
    }
}
