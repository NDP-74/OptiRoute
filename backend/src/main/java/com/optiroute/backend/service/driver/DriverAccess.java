package com.optiroute.backend.service.driver;

import com.optiroute.backend.entity.driver.Driver;
import com.optiroute.backend.repository.UserRepository;
import com.optiroute.backend.repository.driver.DriverRepository;
import com.optiroute.backend.type.UserRole;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

public final class DriverAccess {
    private DriverAccess() {}

    public static Driver requireActive(String login, UserRepository users, DriverRepository drivers) {
        var user = users.findByLogin(login)
            .filter(account -> account.getRole() == UserRole.DRIVER)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Compte chauffeur introuvable."));
        return drivers.findByUserId(user.getId())
            .filter(value -> Boolean.TRUE.equals(value.getIsActive()))
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Compte chauffeur inactif."));
    }
}
