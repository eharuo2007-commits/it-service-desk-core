package com.servicedesk.core.controller;

import com.servicedesk.core.dto.ChatDtos.ChatMessagePageResponse;
import com.servicedesk.core.dto.ChatDtos.ChatMessageResponse;
import com.servicedesk.core.dto.ChatDtos.ReadReceiptResponse;
import com.servicedesk.core.dto.ChatDtos.SendChatMessageRequest;
import com.servicedesk.core.security.CustomUserDetails;
import com.servicedesk.core.service.ChatService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/tickets/{id}/messages")
@Tag(name = "7. Chat do Chamado", description = "Histórico paginado, envio fallback REST e recibos de leitura (restrito ao solicitante, técnico atribuído e ADMIN)")
public class ChatRestController {

    private final ChatService chatService;

    public ChatRestController(ChatService chatService) {
        this.chatService = chatService;
    }

    @GetMapping
    @Operation(summary = "Retorna histórico paginado de mensagens do chamado (filtra notas internas para SOLICITANTE e bloqueia técnico não atribuído)")
    public ResponseEntity<ChatMessagePageResponse> getMessages(
            @PathVariable("id") Long ticketId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "30") int size,
            @AuthenticationPrincipal CustomUserDetails principal) {
        return ResponseEntity.ok(chatService.getMessages(ticketId, page, size, principal));
    }

    @PostMapping
    @Operation(summary = "Fallback REST para envio de mensagem no chat do chamado (também publica no WebSocket STOMP)")
    public ResponseEntity<ChatMessageResponse> sendMessage(
            @PathVariable("id") Long ticketId,
            @Valid @RequestBody SendChatMessageRequest request,
            @AuthenticationPrincipal CustomUserDetails principal) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(chatService.sendMessage(ticketId, request, principal));
    }

    @PostMapping("/{messageId}/read")
    @Operation(summary = "Registra recibo de leitura do participante autenticado até a mensagem informada")
    public ResponseEntity<ReadReceiptResponse> markRead(
            @PathVariable("id") Long ticketId,
            @PathVariable("messageId") Long messageId,
            @AuthenticationPrincipal CustomUserDetails principal) {
        return ResponseEntity.ok(chatService.markRead(ticketId, messageId, principal));
    }
}
