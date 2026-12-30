package com.servicedesk.core.service;

import com.servicedesk.core.domain.entity.Ticket;
import com.servicedesk.core.domain.entity.TicketAuditLog;
import com.servicedesk.core.domain.entity.TicketChatReadReceipt;
import com.servicedesk.core.domain.entity.TicketComment;
import com.servicedesk.core.domain.entity.User;
import com.servicedesk.core.domain.enums.AuditField;
import com.servicedesk.core.domain.enums.Role;
import com.servicedesk.core.domain.enums.TicketStatus;
import com.servicedesk.core.dto.ChatDtos.*;
import com.servicedesk.core.exception.BusinessRuleException;
import com.servicedesk.core.exception.ForbiddenOperationException;
import com.servicedesk.core.exception.ResourceNotFoundException;
import com.servicedesk.core.repository.TicketAuditLogRepository;
import com.servicedesk.core.repository.TicketChatReadReceiptRepository;
import com.servicedesk.core.repository.TicketCommentRepository;
import com.servicedesk.core.repository.TicketRepository;
import com.servicedesk.core.repository.UserRepository;
import com.servicedesk.core.security.CustomUserDetails;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;

@Service
public class ChatService {

    private static final int MAX_PAGE_SIZE = 100;

    private final ChatAccessService chatAccessService;
    private final TicketRepository ticketRepository;
    private final TicketCommentRepository commentRepository;
    private final TicketChatReadReceiptRepository readReceiptRepository;
    private final TicketAuditLogRepository auditLogRepository;
    private final UserRepository userRepository;
    private final SlaService slaService;
    private final SimpMessagingTemplate messagingTemplate;
    private final Clock clock;

    public ChatService(ChatAccessService chatAccessService,
                       TicketRepository ticketRepository,
                       TicketCommentRepository commentRepository,
                       TicketChatReadReceiptRepository readReceiptRepository,
                       TicketAuditLogRepository auditLogRepository,
                       UserRepository userRepository,
                       SlaService slaService,
                       SimpMessagingTemplate messagingTemplate,
                       Clock clock) {
        this.chatAccessService = chatAccessService;
        this.ticketRepository = ticketRepository;
        this.commentRepository = commentRepository;
        this.readReceiptRepository = readReceiptRepository;
        this.auditLogRepository = auditLogRepository;
        this.userRepository = userRepository;
        this.slaService = slaService;
        this.messagingTemplate = messagingTemplate;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public ChatMessagePageResponse getMessages(Long ticketId,
                                               int page,
                                               int size,
                                               CustomUserDetails principal) {
        Ticket ticket = chatAccessService.findTicketAndAssertCanAccessChat(ticketId, principal);

        int safePage = Math.max(0, page);
        int safeSize = Math.min(Math.max(1, size), MAX_PAGE_SIZE);
        Pageable pageable = PageRequest.of(safePage, safeSize);

        Page<TicketComment> commentPage = principal.getRole() == Role.SOLICITANTE
                ? commentRepository.findPublicByTicketIdPaged(ticketId, pageable)
                : commentRepository.findAllByTicketIdPaged(ticketId, pageable);

        List<ChatMessageResponse> messages = commentPage.getContent().stream()
                .map(this::toMessageResponse)
                .toList();

        List<ReadReceiptResponse> receipts = readReceiptRepository.findAllByTicketId(ticketId).stream()
                .map(r -> toReceiptResponse(r, principal.getRole() == Role.SOLICITANTE))
                .toList();

        User tech = ticket.getTechnician();
        boolean canSend = !ticket.getStatus().isTerminal();
        boolean canSendInternal = canSend && chatAccessService.isAssignedTechnicianOrAdmin(ticket, principal);

        return new ChatMessagePageResponse(
                ticket.getId(),
                tech != null,
                tech != null ? tech.getId() : null,
                tech != null ? tech.getName() : null,
                canSend,
                canSendInternal,
                messages,
                receipts,
                commentPage.getNumber(),
                commentPage.getSize(),
                commentPage.getTotalElements(),
                commentPage.getTotalPages(),
                commentPage.hasNext()
        );
    }

    @Transactional
    public ChatMessageResponse sendMessage(Long ticketId,
                                           SendChatMessageRequest request,
                                           CustomUserDetails principal) {
        Ticket ticket = chatAccessService.findTicketAndAssertCanAccessChat(ticketId, principal);

        if (ticket.getStatus() == TicketStatus.CANCELADO) {
            throw new BusinessRuleException("Não é permitido enviar mensagens em chamados CANCELADOS.");
        }
        if (ticket.getStatus() == TicketStatus.FECHADO) {
            throw new BusinessRuleException("Não é permitido enviar mensagens em chamados FECHADOS (sala em modo somente leitura).");
        }
        if (request.internalNote() && !chatAccessService.isAssignedTechnicianOrAdmin(ticket, principal)) {
            throw new ForbiddenOperationException(
                    "Acesso negado: apenas o técnico atribuído ou administradores podem enviar notas técnicas internas."
            );
        }
        if (request.content() == null || request.content().isBlank()) {
            throw new BusinessRuleException("O conteúdo da mensagem não pode ser vazio.");
        }

        User author = userRepository.findById(principal.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Usuário não encontrado com ID: " + principal.getId()));
        LocalDateTime now = LocalDateTime.now(clock);

        TicketComment comment = new TicketComment();
        comment.setTicket(ticket);
        comment.setAuthor(author);
        comment.setContent(request.content().trim());
        comment.setInternalNote(request.internalNote());
        comment.setCreatedAt(now);
        TicketComment saved = commentRepository.save(comment);

        // Registra primeira resposta caso seja o primeiro retorno público de técnico/admin
        if ((principal.getRole() == Role.TECNICO || principal.getRole() == Role.ADMIN)
                && !request.internalNote()
                && ticket.getFirstResponseAt() == null) {
            ticket.setFirstResponseAt(now);
            ticket.setUpdatedAt(now);
            ticketRepository.save(ticket);
        }

        // Retomada automática de SLA caso o solicitante responda enquanto aguardava usuário
        if (principal.getRole() == Role.SOLICITANTE && ticket.getStatus() == TicketStatus.AGUARDANDO_USUARIO) {
            slaService.resumeSlaIfPaused(ticket, now);
            ticket.setStatus(TicketStatus.EM_ATENDIMENTO);
            ticket.setUpdatedAt(now);
            ticketRepository.save(ticket);
            recordAudit(
                    ticket,
                    author,
                    AuditField.STATUS,
                    TicketStatus.AGUARDANDO_USUARIO.name(),
                    TicketStatus.EM_ATENDIMENTO.name(),
                    "Retomada automática de SLA após mensagem do solicitante no chat",
                    now
            );
        }

        // Mensagens comuns de SOLICITANTE/TECNICO não poluem TicketAuditLog; apenas notas internas ficam marcadas no próprio registro.
        ChatMessageResponse response = toMessageResponse(saved);

        // Canal estritamente segregado: notas internas NUNCA são enviadas para /topic/tickets/{id}/chat
        String targetTopic = saved.isInternalNote()
                ? "/topic/tickets/" + ticketId + "/chat/internal"
                : "/topic/tickets/" + ticketId + "/chat";
        messagingTemplate.convertAndSend(targetTopic, response);

        return response;
    }

    @Transactional(readOnly = true)
    public void broadcastTyping(Long ticketId,
                                TypingEventRequest request,
                                CustomUserDetails principal) {
        chatAccessService.findTicketAndAssertCanAccessChat(ticketId, principal);

        TypingEventResponse event = new TypingEventResponse(
                ticketId,
                principal.getId(),
                principal.getName(),
                principal.getRole(),
                request != null && request.typing(),
                LocalDateTime.now(clock)
        );
        messagingTemplate.convertAndSend("/topic/tickets/" + ticketId + "/chat/typing", event);
    }

    @Transactional
    public ReadReceiptResponse markRead(Long ticketId,
                                        Long messageId,
                                        CustomUserDetails principal) {
        Ticket ticket = chatAccessService.findTicketAndAssertCanAccessChat(ticketId, principal);
        TicketComment message = commentRepository.findByIdAndTicketId(messageId, ticketId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Mensagem " + messageId + " não encontrada no chamado " + ticketId + "."
                ));

        if (message.isInternalNote() && !chatAccessService.isAssignedTechnicianOrAdmin(ticket, principal)) {
            throw new ForbiddenOperationException(
                    "Acesso negado: solicitantes não podem registrar leitura de notas técnicas internas."
            );
        }

        User user = userRepository.findById(principal.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Usuário não encontrado com ID: " + principal.getId()));
        LocalDateTime now = LocalDateTime.now(clock);

        TicketChatReadReceipt receipt = readReceiptRepository.findByTicketIdAndUserId(ticketId, principal.getId())
                .orElseGet(() -> {
                    TicketChatReadReceipt created = new TicketChatReadReceipt();
                    created.setTicket(ticket);
                    created.setUser(user);
                    return created;
                });

        TicketComment previous = receipt.getLastReadMessage();
        if (previous == null || message.getId() >= previous.getId()) {
            receipt.setLastReadMessage(message);
        }
        receipt.setReadAt(now);
        TicketChatReadReceipt saved = readReceiptRepository.save(receipt);

        ReadReceiptResponse response = new ReadReceiptResponse(
                user.getId(),
                user.getName(),
                user.getRole(),
                saved.getLastReadMessage() != null ? saved.getLastReadMessage().getId() : null,
                saved.getReadAt()
        );

        // Não expõe ID de nota interna no tópico público de recibos de leitura
        if (!message.isInternalNote()) {
            messagingTemplate.convertAndSend("/topic/tickets/" + ticketId + "/chat/read", response);
        }

        return response;
    }

    private void recordAudit(Ticket ticket,
                             User actor,
                             AuditField field,
                             String oldValue,
                             String newValue,
                             String justification,
                             LocalDateTime timestamp) {
        TicketAuditLog log = new TicketAuditLog();
        log.setTicket(ticket);
        log.setChangedBy(actor);
        log.setFieldName(field);
        log.setOldValue(oldValue);
        log.setNewValue(newValue);
        log.setJustification(justification);
        log.setChangedAt(timestamp);
        auditLogRepository.save(log);
    }

    private ChatMessageResponse toMessageResponse(TicketComment c) {
        return new ChatMessageResponse(
                c.getId(),
                c.getTicket().getId(),
                c.getAuthor().getId(),
                c.getAuthor().getName(),
                c.getAuthor().getRole(),
                c.getContent(),
                c.isInternalNote(),
                c.getCreatedAt()
        );
    }

    private ReadReceiptResponse toReceiptResponse(TicketChatReadReceipt r, boolean maskInternalMessageId) {
        Long lastMsgId = null;
        if (r.getLastReadMessage() != null) {
            if (!maskInternalMessageId || !r.getLastReadMessage().isInternalNote()) {
                lastMsgId = r.getLastReadMessage().getId();
            }
        }
        return new ReadReceiptResponse(
                r.getUser().getId(),
                r.getUser().getName(),
                r.getUser().getRole(),
                lastMsgId,
                r.getReadAt()
        );
    }
}
