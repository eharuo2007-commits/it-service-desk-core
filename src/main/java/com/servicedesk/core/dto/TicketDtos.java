package com.servicedesk.core.dto;

import com.servicedesk.core.domain.enums.AuditField;
import com.servicedesk.core.domain.enums.Role;
import com.servicedesk.core.domain.enums.SlaStatus;
import com.servicedesk.core.domain.enums.TicketPriority;
import com.servicedesk.core.domain.enums.TicketStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDateTime;
import java.util.List;

public final class TicketDtos {

    private TicketDtos() {
    }

    public record CreateTicketRequest(
            @NotBlank(message = "O título do chamado é obrigatório.")
            @Size(min = 5, max = 160, message = "O título deve ter entre 5 e 160 caracteres.")
            String title,

            @NotBlank(message = "A descrição detalhada é obrigatória.")
            @Size(min = 10, max = 4000, message = "A descrição deve ter entre 10 e 4000 caracteres.")
            String description,

            @NotNull(message = "A categoria/fila de atendimento é obrigatória.")
            Long categoryId,

            Long assetId,

            TicketPriority priority,

            Long technicianId
    ) {
    }

    public record UpdateTicketStatusRequest(
            @NotNull(message = "O novo status é obrigatório.")
            TicketStatus status,

            @Size(max = 4000)
            String resolutionSummary,

            @Size(max = 1000)
            String justification
    ) {
    }

    public record UpdateTicketPriorityRequest(
            @NotNull(message = "A nova prioridade é obrigatória.")
            TicketPriority priority,

            @Size(max = 1000)
            String justification
    ) {
    }

    public record AssignTechnicianRequest(
            @NotNull(message = "O identificador do técnico responsável é obrigatório.")
            Long technicianId,

            @Size(max = 1000)
            String justification
    ) {
    }

    public record CreateCommentRequest(
            @NotBlank(message = "O conteúdo do comentário não pode ser vazio.")
            @Size(max = 4000)
            String content,

            boolean internalNote
    ) {
    }

    public record CommentResponse(
            Long id,
            Long authorId,
            String authorName,
            Role authorRole,
            String content,
            boolean internalNote,
            LocalDateTime createdAt
    ) {
    }

    public record AuditLogResponse(
            Long id,
            Long changedById,
            String changedByName,
            Role changedByRole,
            AuditField fieldName,
            String oldValue,
            String newValue,
            String justification,
            LocalDateTime changedAt
    ) {
    }

    public record SlaInfoResponse(
            SlaStatus slaStatus,
            boolean firstResponseMet,
            LocalDateTime firstResponseDueAt,
            LocalDateTime effectiveResolutionDueAt,
            boolean paused,
            long totalPausedMinutes,
            Long remainingResolutionMinutes
    ) {
    }

    public record TicketSummaryResponse(
            Long id,
            String code,
            String title,
            TicketPriority priority,
            TicketStatus status,
            Long requesterId,
            String requesterName,
            String requesterDepartment,
            Long technicianId,
            String technicianName,
            Long categoryId,
            String categoryName,
            String queueCode,
            Long assetId,
            String assetTag,
            String assetHostname,
            LocalDateTime openedAt,
            LocalDateTime resolvedAt,
            LocalDateTime closedAt,
            SlaInfoResponse sla
    ) {
    }

    public record TicketDetailResponse(
            Long id,
            String code,
            String title,
            String description,
            TicketPriority priority,
            TicketStatus status,
            String resolutionSummary,
            String cancellationReason,
            Long requesterId,
            String requesterName,
            String requesterEmail,
            String requesterDepartment,
            Long technicianId,
            String technicianName,
            Long categoryId,
            String categoryName,
            String queueCode,
            Long assetId,
            String assetTag,
            String assetHostname,
            LocalDateTime openedAt,
            LocalDateTime firstResponseAt,
            LocalDateTime resolvedAt,
            LocalDateTime closedAt,
            LocalDateTime cancelledAt,
            LocalDateTime updatedAt,
            SlaInfoResponse sla,
            List<CommentResponse> comments,
            List<AuditLogResponse> auditLogs
    ) {
    }
}
