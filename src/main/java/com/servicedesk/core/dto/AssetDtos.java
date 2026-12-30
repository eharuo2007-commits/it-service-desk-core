package com.servicedesk.core.dto;

import com.servicedesk.core.domain.enums.AssetStatus;
import com.servicedesk.core.domain.enums.AssetType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDateTime;

public final class AssetDtos {

    private AssetDtos() {
    }

    public record AssetRequest(
            @NotBlank(message = "O código de patrimônio é obrigatório.")
            @Size(max = 50)
            String assetTag,

            @NotBlank(message = "O hostname do equipamento é obrigatório.")
            @Size(max = 100)
            String hostname,

            @NotNull(message = "O tipo do ativo é obrigatório.")
            AssetType assetType,

            @Size(max = 120)
            String model,

            Long ownerId,

            @NotNull(message = "O status do ativo é obrigatório.")
            AssetStatus status
    ) {
    }

    public record AssetResponse(
            Long id,
            String assetTag,
            String hostname,
            AssetType assetType,
            String model,
            Long ownerId,
            String ownerName,
            AssetStatus status,
            LocalDateTime createdAt
    ) {
    }
}
