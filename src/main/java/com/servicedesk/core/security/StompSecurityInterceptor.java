package com.servicedesk.core.security;

import com.servicedesk.core.domain.entity.Ticket;
import com.servicedesk.core.service.ChatAccessService;
import org.springframework.http.HttpHeaders;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Component;

import java.security.Principal;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class StompSecurityInterceptor implements ChannelInterceptor {

    private static final String BEARER_PREFIX = "Bearer ";

    private final JwtService jwtService;
    private final CustomUserDetailsService userDetailsService;
    private final ChatAccessService chatAccessService;

    // Rastreia principal por sessionId para revalidação no canal de saída (evicção imediata após reatribuição)
    private final Map<String, CustomUserDetails> sessionPrincipals = new ConcurrentHashMap<>();

    public StompSecurityInterceptor(JwtService jwtService,
                                    CustomUserDetailsService userDetailsService,
                                    ChatAccessService chatAccessService) {
        this.jwtService = jwtService;
        this.userDetailsService = userDetailsService;
        this.chatAccessService = chatAccessService;
    }

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (accessor == null || accessor.getCommand() == null) {
            return message;
        }

        StompCommand command = accessor.getCommand();
        if (command == StompCommand.CONNECT) {
            handleConnect(accessor);
        } else if (command == StompCommand.SUBSCRIBE) {
            handleSubscribe(accessor);
        } else if (command == StompCommand.SEND) {
            handleSend(accessor);
        } else if (command == StompCommand.DISCONNECT && accessor.getSessionId() != null) {
            sessionPrincipals.remove(accessor.getSessionId());
        }

        return message;
    }

    /**
     * Revalidação no canal de saída (clientOutboundChannel):
     * se um técnico for removido/reatribuído enquanto ainda mantém uma assinatura ativa,
     * qualquer frame destinado àquele chamado é imediatamente descartado.
     */
    public ChannelInterceptor outboundAuthorizationInterceptor() {
        return new ChannelInterceptor() {
            @Override
            public Message<?> preSend(Message<?> message, MessageChannel channel) {
                StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
                if (accessor == null || accessor.getCommand() != StompCommand.MESSAGE) {
                    return message;
                }
                String destination = accessor.getDestination();
                Optional<StompDestinationParser.ParsedSubscribe> parsed = StompDestinationParser.parseSubscribe(destination);
                if (parsed.isEmpty()) {
                    return message;
                }
                CustomUserDetails principal = resolvePrincipal(accessor);
                if (principal == null) {
                    return null;
                }
                boolean allowed = chatAccessService.canAccessChat(
                        parsed.get().ticketId(),
                        principal,
                        parsed.get().isInternal()
                );
                return allowed ? message : null;
            }
        };
    }

    private void handleConnect(StompHeaderAccessor accessor) {
        String authHeader = accessor.getFirstNativeHeader(HttpHeaders.AUTHORIZATION);
        if (authHeader == null || !authHeader.startsWith(BEARER_PREFIX)) {
            throw new AccessDeniedException("Autenticação JWT obrigatória no frame CONNECT do STOMP.");
        }

        String token = authHeader.substring(BEARER_PREFIX.length()).trim();
        Optional<String> subjectOpt = jwtService.validateAndExtractSubject(token);
        if (subjectOpt.isEmpty()) {
            throw new AccessDeniedException("Token JWT inválido ou expirado para conexão WebSocket.");
        }

        try {
            UserDetails loaded = userDetailsService.loadUserByUsername(subjectOpt.get());
            if (!(loaded instanceof CustomUserDetails principal) || !principal.isEnabled()) {
                throw new AccessDeniedException("Usuário inativo ou inválido.");
            }
            Authentication authentication = new UsernamePasswordAuthenticationToken(
                    principal,
                    null,
                    principal.getAuthorities()
            );
            accessor.setUser(authentication);
            if (accessor.getSessionId() != null) {
                sessionPrincipals.put(accessor.getSessionId(), principal);
            }
        } catch (UsernameNotFoundException ex) {
            throw new AccessDeniedException("Usuário do token JWT não encontrado.");
        }
    }

    private void handleSubscribe(StompHeaderAccessor accessor) {
        CustomUserDetails principal = requirePrincipal(accessor);
        String destination = accessor.getDestination();

        Optional<StompDestinationParser.ParsedSubscribe> parsed = StompDestinationParser.parseSubscribe(destination);
        if (parsed.isEmpty()) {
            throw new AccessDeniedException("Destino STOMP SUBSCRIBE não permitido: " + destination);
        }

        StompDestinationParser.ParsedSubscribe sub = parsed.get();
        Ticket ticket = chatAccessService.findTicketAndAssertCanAccessChat(sub.ticketId(), principal);
        if (sub.isInternal()) {
            chatAccessService.assertCanAccessInternalChat(ticket, principal);
        }
    }

    private void handleSend(StompHeaderAccessor accessor) {
        CustomUserDetails principal = requirePrincipal(accessor);
        String destination = accessor.getDestination();

        Optional<StompDestinationParser.ParsedSend> parsed = StompDestinationParser.parseSend(destination);
        if (parsed.isEmpty()) {
            throw new AccessDeniedException("Destino STOMP SEND não permitido: " + destination);
        }

        chatAccessService.findTicketAndAssertCanAccessChat(parsed.get().ticketId(), principal);
    }

    private CustomUserDetails requirePrincipal(StompHeaderAccessor accessor) {
        CustomUserDetails principal = resolvePrincipal(accessor);
        if (principal == null) {
            throw new AccessDeniedException("Conexão STOMP não autenticada.");
        }
        return principal;
    }

    private CustomUserDetails resolvePrincipal(StompHeaderAccessor accessor) {
        Principal user = accessor.getUser();
        if (user instanceof Authentication auth && auth.getPrincipal() instanceof CustomUserDetails details) {
            return details;
        }
        if (accessor.getSessionId() != null) {
            return sessionPrincipals.get(accessor.getSessionId());
        }
        return null;
    }
}
