package com.optiroute.backend.service.driver;

import com.optiroute.backend.dto.request.driver.DriverRequest;
import com.optiroute.backend.entity.User;
import com.optiroute.backend.entity.driver.Driver;
import com.optiroute.backend.repository.UserRepository;
import com.optiroute.backend.repository.driver.DriverRepository;
import com.optiroute.backend.repository.fee.DriverFeeRepository;
import com.optiroute.backend.service.vehicle.SemiTrailerService;
import com.optiroute.backend.service.vehicle.TractorService;
import com.optiroute.backend.type.UserRole;
import com.optiroute.backend.type.driver.DriverCostType;
import com.optiroute.backend.type.driver.DriverType;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.math.BigDecimal;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class DriverServiceAuthTest {
    private final DriverRepository drivers = mock(DriverRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);
    private final DriverService service = new DriverService(
            drivers, users, passwordEncoder, mock(TractorService.class), mock(SemiTrailerService.class),
            mock(DriverFeeRepository.class));

    @Test
    void createsDriverAccountWithEncodedGeneratedLoginAsPassword() {
        when(users.existsByLogin("JDUPONT")).thenReturn(true);
        when(passwordEncoder.encode("JDUPONT2")).thenReturn("encoded-password");
        when(users.save(any(User.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(drivers.save(any(Driver.class))).thenAnswer(invocation -> invocation.getArgument(0));

        var response = service.createDriver(new DriverRequest(
                "Jean", "Dupont", BigDecimal.valueOf(42000), BigDecimal.valueOf(151),
                null, null, DriverCostType.FIXED, DriverType.REGIONAL,
                null, null, null));

        assertEquals("JDUPONT2", response.login());
        verify(users).save(argThat(user ->
                user.getRole() == UserRole.DRIVER
                        && user.getLogin().equals("JDUPONT2")
                        && user.getPassword().equals("encoded-password")));
        verify(drivers).save(argThat(driver ->
                driver.getUser() != null && driver.getUser().getLogin().equals("JDUPONT2")));
    }

    @Test
    void keepsPasswordUnchangedWhenDriverNameAndLoginChange() {
        User user = new User();
        user.setId(5L);
        user.setLogin("JDUPONT");
        user.setPassword("existing-hash");
        Driver driver = new Driver();
        driver.setUser(user);
        when(drivers.findById(2L)).thenReturn(Optional.of(driver));
        when(drivers.save(any(Driver.class))).thenAnswer(invocation -> invocation.getArgument(0));

        service.updateDriver(2L, new DriverRequest(
                "Jean", "Durand", BigDecimal.valueOf(42000), BigDecimal.valueOf(151),
                null, null, DriverCostType.FIXED, DriverType.REGIONAL,
                null, null, null));

        assertEquals("JDURAND", user.getLogin());
        assertEquals("existing-hash", user.getPassword());
        verifyNoInteractions(passwordEncoder);
    }
}
