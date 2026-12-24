package com.optiroute.backend.security;

import com.optiroute.backend.type.UserRole;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class JwtServiceTest {
    @Test
    void roundTripsLoginAndRoleClaims() {
        JwtService service = new JwtService("01234567890123456789012345678901");

        String token = service.generateToken("driver-login", UserRole.DRIVER);

        assertEquals("driver-login", service.extractLogin(token));
        assertEquals(UserRole.DRIVER, service.extractRole(token));
    }
}
