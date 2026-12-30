package com.servicedesk.core.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDateTime;

public final class CategoryDtos {

    private CategoryDtos() {
    }

    public record CategoryRequest(
            @NotBlank(message = "O nome da categoria é obrigatório.")
            @Size(max = 100)
            String name,

            @Size(max = 300)
            String description,

            @NotBlank(message = "O código da fila é obrigatório (ex.: FILA-NET).")
            @Size(max = 40)
            String queueCode,

            @NotNull(message = "O SLA de primeira resposta (em horas) é obrigatório.")
            @Min(value = 1, message = "O SLA de primeira resposta deve ser de ao menos 1 hora.")
            Integer slaFirstResponseHours,

            @NotNull(message = "O SLA de resolução (em horas) é obrigatório.")
            @Min(value = 1, message = "O SLA de resolução deve ser de ao menos 1 hora.")
            Integer slaResolutionHours,

            Boolean active
    ) {
    }

    public record CategoryResponse(
            Long id,
            String name,
            String description,
            String queueCode,
            Integer slaFirstResponseHours,
            Integer slaResolutionHours,
            boolean active,
            LocalDateTime createdAt
    ) {
    }
}
