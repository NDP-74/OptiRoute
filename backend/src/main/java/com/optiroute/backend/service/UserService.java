package com.optiroute.backend.service;

import com.optiroute.backend.dto.request.UserRequest;
import com.optiroute.backend.dto.request.UserUpdateRequest;
import com.optiroute.backend.dto.request.ChangePasswordRequest;
import com.optiroute.backend.dto.response.UserResponse;
import com.optiroute.backend.entity.User;
import com.optiroute.backend.repository.UserRepository;
import com.optiroute.backend.type.UserRole;

import jakarta.persistence.EntityNotFoundException;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@Service
public class UserService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    public UserService(UserRepository userRepository, PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Transactional(readOnly = true)
    public List<UserResponse> getAllUsers() {
        return userRepository.findAllByRole(UserRole.OPERATOR).stream().map(this::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public UserResponse getCurrentUser(String login) {
        User user = userRepository.findByLogin(login).orElseThrow(() -> new EntityNotFoundException("User not found"));

        return toResponse(user);
    }

    @Transactional
    public void changePassword(String login, ChangePasswordRequest request) {
        User user = userRepository.findByLogin(login).orElseThrow(() -> new EntityNotFoundException("User not found"));

        if (user.getRole() == UserRole.DRIVER) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Driver password changes are not available.");
        }
        if (user.getPassword() == null || !passwordEncoder.matches(request.currentPassword(), user.getPassword())) {
            throw new IllegalArgumentException("Current password is incorrect");
        }

        user.setPassword(passwordEncoder.encode(request.newPassword()));
        userRepository.save(user);
    }

    @Transactional
    public UserResponse createUser(UserRequest request) {
        User user = new User();

        String login = request.getLogin().strip();
        if (userRepository.existsByLogin(login)) {
            throw new IllegalArgumentException("Login already used");
        }
        user.setLogin(login);
        user.setPassword(passwordEncoder.encode(request.getPassword()));
        user.setRole(UserRole.OPERATOR);
        user.setFirstName(request.getFirstName());
        user.setLastName(request.getLastName());

        User savedUser = userRepository.save(user);

        return toResponse(savedUser);
    }

    @Transactional
    public void deleteUser(Long id) {
        User user = userRepository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("User not found with id " + id));
        if (user.getRole() != UserRole.OPERATOR) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Driver accounts must be deleted with their driver.");
        }
        userRepository.deleteById(id);
    }

    @Transactional
    public UserResponse updateUser(Long id, UserUpdateRequest request) {

        User user = userRepository.findById(id).orElseThrow(() -> new EntityNotFoundException("User not found with id " + id));
        if (user.getRole() != UserRole.OPERATOR) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Driver accounts must be managed with their driver.");
        }

        userRepository.findByLogin(request.login().strip()).filter(existingUser -> !existingUser.getId().equals(id)).ifPresent(existingUser -> {
            throw new IllegalArgumentException("Login already used");
        });

        user.setLogin(request.login().strip());
        user.setFirstName(request.firstName());
        user.setLastName(request.lastName());

        if (request.password() != null && !request.password().isBlank()) {
            user.setPassword(passwordEncoder.encode(request.password()));
        }

        User updatedUser = userRepository.save(user);
        return toResponse(updatedUser);
    }

    private UserResponse toResponse(User user) {
        return UserResponse.builder().id(user.getId()).login(user.getLogin()).role(user.getRole())
                .firstName(user.getFirstName()).lastName(user.getLastName()).build();
    }
}