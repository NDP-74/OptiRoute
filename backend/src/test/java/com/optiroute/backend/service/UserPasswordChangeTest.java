package com.optiroute.backend.service;

import com.optiroute.backend.dto.request.ChangePasswordRequest;
import com.optiroute.backend.entity.User;
import com.optiroute.backend.repository.UserRepository;
import com.optiroute.backend.type.UserRole;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class UserPasswordChangeTest {
    private final UserRepository users = mock(UserRepository.class);
    private final PasswordEncoder passwords = mock(PasswordEncoder.class);
    private final UserService service = new UserService(users, passwords);

    @Test
    void refusesDriverPasswordChanges() {
        User driver = new User();
        driver.setRole(UserRole.DRIVER);
        when(users.findByLogin("driver")).thenReturn(Optional.of(driver));

        var exception = assertThrows(ResponseStatusException.class,
                () -> service.changePassword("driver", new ChangePasswordRequest("old", "new-password")));

        assertEquals(HttpStatus.FORBIDDEN, exception.getStatusCode());
        verifyNoInteractions(passwords);
        verify(users, never()).save(any());
    }

    @Test
    void continuesToAllowOperatorPasswordChanges() {
        User operator = new User();
        operator.setRole(UserRole.OPERATOR);
        operator.setPassword("old-hash");
        when(users.findByLogin("operator")).thenReturn(Optional.of(operator));
        when(passwords.matches("old-password", "old-hash")).thenReturn(true);
        when(passwords.encode("new-password")).thenReturn("new-hash");

        service.changePassword("operator", new ChangePasswordRequest("old-password", "new-password"));

        assertEquals("new-hash", operator.getPassword());
        verify(users).save(operator);
    }
}
