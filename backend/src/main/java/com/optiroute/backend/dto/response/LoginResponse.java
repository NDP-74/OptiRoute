package com.optiroute.backend.dto.response;

import com.optiroute.backend.type.UserRole;
import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
public class LoginResponse {
    private String token;
    private String firstName;
    private String lastName;
    private UserRole role;
}