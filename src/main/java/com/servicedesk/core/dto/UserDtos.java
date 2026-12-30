package com.servicedesk.core.dto;

import com.servicedesk.core.domain.enums.Role;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDateTime;
import java.util.Set;

public final class UserDtos {

    private UserDtos() {
    }

    public record CreateUserRequest(
            @NotBlank(message = "O nome é obrigatório.")
            @Size(max = 120, message = "O nome deve ter no máximo 120 caracteres.")
            String name,

            @NotBlank(message = "O e-mail corporativo é obrigatório.")
            @Email(message = "Formato de e-mail inválido.")
            @Size(max = 160)
            String email,

            @NotBlank(message = "O departamento é obrigatório.")
            @Size(max = 100)
            String department,

            @NotBlank(message = "A senha inicial é obrigatória.")
            @Size(min = 8, max = 100, message = "A senha deve conter entre 8 e 100 caracteres.")
            String password,

            @NotNull(message = "O perfil de acesso é obrigatório.")
            Role role,

            Set<Long> assignedQueueIds
    ) {
    }

    public record UpdateUserRequest(
            @NotBlank(message = "O nome é obrigatório.")
            @Size(max = 120)
            String name,

            @NotBlank(message = "O departamento é obrigatório.")
            @Size(max = 100)
            String department,

            @NotNull(message = "O perfil de acesso é obrigatório.")
            Role role,

            @NotNull(message = "O status ativo/inativo é obrigatório.")
            Boolean active,

            @Size(min = 8, max = 100, message = "A nova senha deve conter entre 8 e 100 caracteres.")
            String newPassword,

            Set<Long> assignedQueueIds
    ) {
    }

    public record UserResponse(
            Long id,
            String name,
            String email,
            String department,
            Role role,
            boolean active,
            Set<Long> assignedQueueIds,
            Set<String> assignedQueueNames,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {
    }
}
