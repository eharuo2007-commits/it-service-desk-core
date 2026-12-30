package com.servicedesk.core.dto;

import com.servicedesk.core.domain.enums.Role;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.LocalDateTime;
import java.util.List;

public final class ChatDtos {

    private ChatDtos() {
    }

    public record SendChatMessageRequest(
            @NotBlank(message = "A mensagem não pode estar vazia.")
            @Size(max = 4000, message = "A mensagem deve ter no máximo 4000 caracteres.")
            String content,

            boolean internalNote
    ) {
    }

    public record ChatMessageResponse(
            Long id,
            Long ticketId,
            Long authorId,
            String authorName,
            Role authorRole,
            String content,
            boolean internalNote,
            LocalDateTime createdAt
    ) {
    }

    public record ReadReceiptResponse(
            Long userId,
            String userName,
            Role userRole,
            Long lastReadMessageId,
            LocalDateTime readAt
    ) {
    }

    public record ChatMessagePageResponse(
            Long ticketId,
            boolean hasAssignedTechnician,
            Long assignedTechnicianId,
            String assignedTechnicianName,
            boolean canSend,
            boolean canSendInternalNote,
            List<ChatMessageResponse> messages,
            List<ReadReceiptResponse> readReceipts,
            int page,
            int size,
            long totalElements,
            int totalPages,
            boolean hasNext
    ) {
    }

    public record TypingEventRequest(
            boolean typing
    ) {
    }

    public record TypingEventResponse(
            Long ticketId,
            Long userId,
            String userName,
            Role userRole,
            boolean typing,
            LocalDateTime timestamp
    ) {
    }
}
