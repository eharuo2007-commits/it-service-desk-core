package com.servicedesk.core.dto;

import com.servicedesk.core.domain.enums.Role;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

import java.util.Set;

public final class AuthDtos {

    private AuthDtos() {
    }

    public record LoginRequest(
            @NotBlank(message = "O e-mail corporativo é obrigatório.")
            @Email(message = "Informe um e-mail válido.")
            String email,

            @NotBlank(message = "A senha é obrigatória.")
            String password
    ) {
    }

    public record AuthenticatedUserResponse(
            Long id,
            String name,
            String email,
            String department,
            Role role,
            Set<Long> assignedQueueIds
    ) {
    }

    public record LoginResponse(
            String accessToken,
            String tokenType,
            long expiresInSeconds,
            AuthenticatedUserResponse user
    ) {
    }
}
