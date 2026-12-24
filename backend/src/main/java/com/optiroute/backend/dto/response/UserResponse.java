package com.optiroute.backend.dto.response;

import lombok.Builder;
import lombok.Getter;
import com.optiroute.backend.type.UserRole;

@Getter
@Builder
public class UserResponse {
    private Long id;
    private String login;
    private UserRole role;
    private String firstName;
    private String lastName;
}