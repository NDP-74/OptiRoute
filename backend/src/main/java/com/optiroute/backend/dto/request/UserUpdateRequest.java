package com.optiroute.backend.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record UserUpdateRequest(
        @NotBlank @Size(max = 255) String login,

        @NotBlank String firstName,

        @NotBlank String lastName,

        @Size(min = 8) String password) {
}