package com.servicedesk.core.controller;

import com.servicedesk.core.dto.ChatDtos.SendChatMessageRequest;
import com.servicedesk.core.dto.ChatDtos.TypingEventRequest;
import com.servicedesk.core.security.CustomUserDetails;
import com.servicedesk.core.service.ChatService;
import org.springframework.messaging.handler.annotation.DestinationVariable;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;

import java.security.Principal;

@Controller
public class ChatStompController {

    private final ChatService chatService;

    public ChatStompController(ChatService chatService) {
        this.chatService = chatService;
    }

    @MessageMapping("/tickets/{ticketId}/chat.send")
    public void handleSendMessage(@DestinationVariable Long ticketId,
                                  @Payload SendChatMessageRequest request,
                                  Principal principal) {
        CustomUserDetails user = extractUser(principal);
        chatService.sendMessage(ticketId, request, user);
    }

    @MessageMapping("/tickets/{ticketId}/chat.typing")
    public void handleTyping(@DestinationVariable Long ticketId,
                             @Payload TypingEventRequest request,
                             Principal principal) {
        CustomUserDetails user = extractUser(principal);
        chatService.broadcastTyping(ticketId, request, user);
    }

    private CustomUserDetails extractUser(Principal principal) {
        if (principal instanceof Authentication auth && auth.getPrincipal() instanceof CustomUserDetails details) {
            return details;
        }
        throw new AccessDeniedException("Sessão WebSocket não autenticada.");
    }
}
