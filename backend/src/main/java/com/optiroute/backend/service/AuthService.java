package com.optiroute.backend.service;

import com.optiroute.backend.dto.request.LoginRequest;
import com.optiroute.backend.dto.response.LoginResponse;
import com.optiroute.backend.entity.User;
import com.optiroute.backend.repository.UserRepository;
import com.optiroute.backend.repository.driver.DriverRepository;
import com.optiroute.backend.security.JwtService;
import com.optiroute.backend.type.UserRole;

import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AuthService {

    private final UserRepository userRepository;
    private final DriverRepository driverRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;

    // Hash factice comparé quand le login est inconnu ou sans mot de passe.
    private final String unknownUserHash;

    public AuthService(UserRepository userRepository, DriverRepository driverRepository,
            PasswordEncoder passwordEncoder, JwtService jwtService) {
        this.userRepository = userRepository;
        this.driverRepository = driverRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.unknownUserHash = passwordEncoder.encode("unknown-user-password");
    }

    public LoginResponse login(LoginRequest request) {
        User user = userRepository.findByLogin(request.getLogin().strip()).orElse(null);
        String passwordHash = user == null || user.getPassword() == null ? unknownUserHash : user.getPassword();
        boolean passwordMatches = passwordEncoder.matches(request.getPassword(), passwordHash);

        if (user == null || user.getPassword() == null || !passwordMatches || !isAccountActive(user)) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Identifiant ou mot de passe incorrect.");
        }

        String token = jwtService.generateToken(user.getLogin(), user.getRole());

        return LoginResponse.builder()
                .token(token)
                .firstName(user.getFirstName())
                .lastName(user.getLastName())
                .role(user.getRole())
                .build();
    }

    private boolean isAccountActive(User user) {
        if (user.getRole() != UserRole.DRIVER) {
            return true;
        }
        return driverRepository.findByUserId(user.getId())
                .map(driver -> Boolean.TRUE.equals(driver.getIsActive()))
                .orElse(false);
    }
}