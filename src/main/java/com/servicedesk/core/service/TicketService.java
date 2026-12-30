package com.servicedesk.core.service;

import com.servicedesk.core.config.ServiceDeskProperties;
import com.servicedesk.core.domain.entity.*;
import com.servicedesk.core.domain.enums.*;
import com.servicedesk.core.dto.TicketDtos.*;
import com.servicedesk.core.exception.BusinessRuleException;
import com.servicedesk.core.exception.ForbiddenOperationException;
import com.servicedesk.core.exception.ResourceNotFoundException;
import com.servicedesk.core.repository.*;
import com.servicedesk.core.security.CustomUserDetails;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Set;

@Service
public class TicketService {

    private final TicketRepository ticketRepository;
    private final UserRepository userRepository;
    private final CategoryRepository categoryRepository;
    private final AssetRepository assetRepository;
    private final TicketCommentRepository commentRepository;
    private final TicketAuditLogRepository auditLogRepository;
    private final SlaService slaService;
    private final ServiceDeskProperties properties;
    private final JdbcTemplate jdbcTemplate;
    private final Clock clock;

    public TicketService(TicketRepository ticketRepository,
                         UserRepository userRepository,
                         CategoryRepository categoryRepository,
                         AssetRepository assetRepository,
                         TicketCommentRepository commentRepository,
                         TicketAuditLogRepository auditLogRepository,
                         SlaService slaService,
                         ServiceDeskProperties properties,
                         JdbcTemplate jdbcTemplate,
                         Clock clock) {
        this.ticketRepository = ticketRepository;
        this.userRepository = userRepository;
        this.categoryRepository = categoryRepository;
        this.assetRepository = assetRepository;
        this.commentRepository = commentRepository;
        this.auditLogRepository = auditLogRepository;
        this.slaService = slaService;
        this.properties = properties;
        this.jdbcTemplate = jdbcTemplate;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<TicketSummaryResponse> listTickets(TicketStatus statusFilter,
                                                   TicketPriority priorityFilter,
                                                   SlaStatus slaFilter,
                                                   Long categoryIdFilter,
                                                   CustomUserDetails principal) {
        List<Ticket> baseTickets = switch (principal.getRole()) {
            case SOLICITANTE -> ticketRepository.findByRequesterIdWithDetails(principal.getId());
            case TECNICO -> {
                Set<Long> queues = principal.getAssignedQueueIds();
                yield queues.isEmpty()
                        ? ticketRepository.findByTechnicianIdWithDetails(principal.getId())
                        : ticketRepository.findForTechnicianQueues(principal.getId(), queues);
            }
            case ADMIN -> ticketRepository.findAllWithDetails();
        };

        return baseTickets.stream()
                .filter(t -> statusFilter == null || t.getStatus() == statusFilter)
                .filter(t -> priorityFilter == null || t.getPriority() == priorityFilter)
                .filter(t -> categoryIdFilter == null || Objects.equals(t.getCategory().getId(), categoryIdFilter))
                .map(this::toSummaryResponse)
                .filter(dto -> slaFilter == null || dto.sla().slaStatus() == slaFilter)
                .toList();
    }

    @Transactional(readOnly = true)
    public TicketDetailResponse getTicketDetail(Long ticketId, CustomUserDetails principal) {
        Ticket ticket = findTicketOrThrow(ticketId);
        assertCanViewTicket(ticket, principal);
        return buildDetailResponse(ticket, principal);
    }

    @Transactional
    public TicketDetailResponse createTicket(CreateTicketRequest request, CustomUserDetails principal) {
        User requester = findUserOrThrow(principal.getId());
        Category category = categoryRepository.findById(request.categoryId())
                .orElseThrow(() -> new ResourceNotFoundException("Categoria não encontrada com ID: " + request.categoryId()));

        if (!category.isActive()) {
            throw new BusinessRuleException("Não é possível abrir chamado em uma categoria/fila inativa.");
        }

        Asset asset = null;
        if (request.assetId() != null) {
            asset = assetRepository.findByIdWithOwner(request.assetId())
                    .orElseThrow(() -> new ResourceNotFoundException("Ativo de TI não encontrado com ID: " + request.assetId()));
            if (asset.getStatus() == AssetStatus.BAIXADO) {
                throw new BusinessRuleException("Não é permitido vincular chamado a um ativo com status BAIXADO.");
            }
            if (principal.getRole() == Role.SOLICITANTE
                    && asset.getOwner() != null
                    && !asset.getOwner().getId().equals(principal.getId())) {
                throw new ForbiddenOperationException("Solicitante não pode vincular equipamento pertencente a outro colaborador.");
            }
        }

        if (principal.getRole() == Role.SOLICITANTE && request.technicianId() != null) {
            throw new ForbiddenOperationException("Solicitante não possui permissão para designar técnico na abertura.");
        }

        User technician = null;
        if (request.technicianId() != null) {
            technician = resolveAssignableTechnician(request.technicianId());
        }

        LocalDateTime now = LocalDateTime.now(clock);
        Ticket ticket = new Ticket();
        ticket.setCode(generateUniqueTicketCode(now.getYear()));
        ticket.setTitle(request.title().trim());
        ticket.setDescription(request.description().trim());
        ticket.setRequester(requester);
        ticket.setTechnician(technician);
        ticket.setCategory(category);
        ticket.setAsset(asset);
        ticket.setPriority(request.priority() != null ? request.priority() : TicketPriority.MEDIA);
        ticket.setStatus(TicketStatus.ABERTO);
        ticket.setOpenedAt(now);
        ticket.setUpdatedAt(now);
        slaService.applyInitialDeadlines(ticket, category);

        Ticket saved = ticketRepository.save(ticket);
        recordAudit(saved, requester, AuditField.CREATED, null, TicketStatus.ABERTO.name(), "Abertura do chamado");
        if (technician != null) {
            recordAudit(saved, requester, AuditField.TECHNICIAN, null, technician.getName(), "Designação inicial na abertura");
        }

        return buildDetailResponse(saved, principal);
    }

    @Transactional
    public TicketDetailResponse assignTechnician(Long ticketId,
                                                 AssignTechnicianRequest request,
                                                 CustomUserDetails principal) {
        if (principal.getRole() == Role.SOLICITANTE) {
            throw new ForbiddenOperationException("Solicitante não possui permissão para atribuir técnico responsável.");
        }

        Ticket ticket = findTicketOrThrow(ticketId);
        assertCanViewTicket(ticket, principal);
        assertNotTerminal(ticket);

        User actor = findUserOrThrow(principal.getId());
        User targetTech = resolveAssignableTechnician(request.technicianId());
        String oldTech = ticket.getTechnician() != null ? ticket.getTechnician().getName() : "NÃO_ATRIBUÍDO";

        if (ticket.getTechnician() != null && ticket.getTechnician().getId().equals(targetTech.getId())) {
            throw new BusinessRuleException("O chamado já está atribuído a este técnico.");
        }

        ticket.setTechnician(targetTech);
        ticket.setUpdatedAt(LocalDateTime.now(clock));
        ticketRepository.save(ticket);

        recordAudit(ticket, actor, AuditField.TECHNICIAN, oldTech, targetTech.getName(), request.justification());
        return buildDetailResponse(ticket, principal);
    }

    @Transactional
    public TicketDetailResponse updatePriority(Long ticketId,
                                               UpdateTicketPriorityRequest request,
                                               CustomUserDetails principal) {
        if (principal.getRole() == Role.SOLICITANTE) {
            throw new ForbiddenOperationException("Solicitante não possui permissão para editar a prioridade do chamado.");
        }

        Ticket ticket = findTicketOrThrow(ticketId);
        assertCanViewTicket(ticket, principal);
        assertNotTerminal(ticket);

        TicketPriority oldPriority = ticket.getPriority();
        TicketPriority newPriority = request.priority();
        if (oldPriority == newPriority) {
            throw new BusinessRuleException("O chamado já possui prioridade " + newPriority + ".");
        }

        User actor = findUserOrThrow(principal.getId());
        ticket.setPriority(newPriority);
        ticket.setUpdatedAt(LocalDateTime.now(clock));
        ticketRepository.save(ticket);

        recordAudit(ticket, actor, AuditField.PRIORITY, oldPriority.name(), newPriority.name(), request.justification());
        return buildDetailResponse(ticket, principal);
    }

    @Transactional
    public TicketDetailResponse transitionStatus(Long ticketId,
                                                 UpdateTicketStatusRequest request,
                                                 CustomUserDetails principal) {
        Ticket ticket = findTicketOrThrow(ticketId);
        assertCanViewTicket(ticket, principal);
        assertNotTerminal(ticket);

        TicketStatus current = ticket.getStatus();
        TicketStatus target = request.status();

        if (current == target) {
            throw new BusinessRuleException("O chamado já se encontra no status " + current + ".");
        }
        if (target == TicketStatus.ABERTO) {
            throw new BusinessRuleException("Não é permitido retornar um chamado para o status inicial ABERTO.");
        }

        User actor = findUserOrThrow(principal.getId());
        LocalDateTime now = LocalDateTime.now(clock);
        AuditField auditField = AuditField.STATUS;
        String auditNotes = trimOrNull(request.justification());

        switch (target) {
            case EM_ATENDIMENTO -> {
                if (current == TicketStatus.ABERTO) {
                    assertTechnicianOrAdmin(principal, "Apenas técnicos ou administradores podem iniciar o atendimento.");
                    autoAssignIfUnassigned(ticket, actor, principal);
                    if (ticket.getFirstResponseAt() == null) {
                        ticket.setFirstResponseAt(now);
                    }
                } else if (current == TicketStatus.AGUARDANDO_USUARIO) {
                    // Solicitante dono, técnico da fila ou admin podem retomar o atendimento
                    slaService.resumeSlaIfPaused(ticket, now);
                } else if (current == TicketStatus.RESOLVIDO) {
                    // Regra de Reabertura ITIL: exige justificativa auditada e respeito à janela máxima
                    if (auditNotes == null) {
                        throw new BusinessRuleException(
                                "A reabertura de chamado RESOLVIDO exige justificativa obrigatória para auditoria."
                        );
                    }
                    validateReopenWindow(ticket, now);
                    LocalDateTime previousResolvedAt = ticket.getResolvedAt();
                    ticket.setResolvedAt(null);
                    slaService.shiftDeadlinesOnReopen(ticket, previousResolvedAt, now);
                    auditField = AuditField.REOPEN;
                } else {
                    throw invalidTransition(current, target);
                }
            }

            case AGUARDANDO_USUARIO -> {
                assertTechnicianOrAdmin(principal, "Apenas técnicos ou administradores podem colocar o chamado em espera do usuário.");
                if (current != TicketStatus.EM_ATENDIMENTO) {
                    throw invalidTransition(current, target);
                }
                slaService.pauseSla(ticket, now);
            }

            case RESOLVIDO -> {
                assertTechnicianOrAdmin(principal, "Solicitantes não possuem permissão para marcar chamados como RESOLVIDO.");
                if (current != TicketStatus.EM_ATENDIMENTO) {
                    throw new BusinessRuleException(
                            "Transição inválida: o chamado deve estar EM_ATENDIMENTO antes de ser marcado como RESOLVIDO."
                    );
                }
                String solution = trimOrNull(request.resolutionSummary());
                if (solution == null) {
                    throw new BusinessRuleException(
                            "É obrigatório informar o resumo da solução técnica para marcar o chamado como RESOLVIDO."
                    );
                }
                ticket.setResolutionSummary(solution);
                ticket.setResolvedAt(now);
                if (ticket.getFirstResponseAt() == null) {
                    ticket.setFirstResponseAt(now);
                }
                if (auditNotes == null) {
                    auditNotes = solution;
                }
            }

            case FECHADO -> {
                if (current != TicketStatus.RESOLVIDO) {
                    throw new BusinessRuleException(
                            "Transição inválida: um chamado só pode ser FECHADO após estar RESOLVIDO."
                    );
                }
                ticket.setClosedAt(now);
            }

            case CANCELADO -> {
                if (current == TicketStatus.RESOLVIDO) {
                    throw new BusinessRuleException(
                            "Chamados já RESOLVIDOS não podem ser cancelados; feche ou reabra dentro do prazo."
                    );
                }
                if (auditNotes == null) {
                    throw new BusinessRuleException(
                            "É obrigatório informar uma justificativa para cancelar o chamado."
                    );
                }
                slaService.resumeSlaIfPaused(ticket, now);
                ticket.setCancellationReason(auditNotes);
                ticket.setCancelledAt(now);
            }

            default -> throw invalidTransition(current, target);
        }

        ticket.setStatus(target);
        ticket.setUpdatedAt(now);
        ticketRepository.save(ticket);

        recordAudit(ticket, actor, auditField, current.name(), target.name(), auditNotes);
        return buildDetailResponse(ticket, principal);
    }

    @Transactional
    public CommentResponse addComment(Long ticketId,
                                      CreateCommentRequest request,
                                      CustomUserDetails principal) {
        Ticket ticket = findTicketOrThrow(ticketId);
        assertCanViewTicket(ticket, principal);
        assertNotTerminal(ticket);

        if (request.internalNote() && principal.getRole() == Role.SOLICITANTE) {
            throw new ForbiddenOperationException(
                    "Acesso negado: solicitantes não podem criar notas técnicas internas."
            );
        }

        User author = findUserOrThrow(principal.getId());
        LocalDateTime now = LocalDateTime.now(clock);

        TicketComment comment = new TicketComment();
        comment.setTicket(ticket);
        comment.setAuthor(author);
        comment.setContent(request.content().trim());
        comment.setInternalNote(request.internalNote());
        comment.setCreatedAt(now);
        TicketComment savedComment = commentRepository.save(comment);

        // Registra primeira resposta caso seja o primeiro retorno público de técnico/admin
        if ((principal.getRole() == Role.TECNICO || principal.getRole() == Role.ADMIN)
                && !request.internalNote()
                && ticket.getFirstResponseAt() == null) {
            ticket.setFirstResponseAt(now);
            ticket.setUpdatedAt(now);
            ticketRepository.save(ticket);
        }

        // Se o chamado aguardava retorno do usuário e o próprio solicitante respondeu, retoma o SLA automaticamente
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
                    "Retomada automática de SLA após resposta do solicitante"
            );
        }

        return toCommentResponse(savedComment);
    }

    @Transactional(readOnly = true)
    public List<CommentResponse> listComments(Long ticketId, CustomUserDetails principal) {
        Ticket ticket = findTicketOrThrow(ticketId);
        assertCanViewTicket(ticket, principal);

        List<TicketComment> comments = principal.getRole() == Role.SOLICITANTE
                ? commentRepository.findPublicByTicketId(ticketId)
                : commentRepository.findAllByTicketId(ticketId);
        return comments.stream().map(this::toCommentResponse).toList();
    }

    @Transactional(readOnly = true)
    public List<AuditLogResponse> listAuditLogs(Long ticketId, CustomUserDetails principal) {
        Ticket ticket = findTicketOrThrow(ticketId);
        assertCanViewTicket(ticket, principal);
        return auditLogRepository.findByTicketIdOrderByChangedAtAsc(ticketId).stream()
                .map(this::toAuditResponse)
                .toList();
    }

    private void assertCanViewTicket(Ticket ticket, CustomUserDetails principal) {
        if (principal.getRole() == Role.ADMIN) {
            return;
        }
        if (principal.getRole() == Role.SOLICITANTE) {
            if (!ticket.getRequester().getId().equals(principal.getId())) {
                throw new ForbiddenOperationException(
                        "Acesso negado: solicitantes só podem visualizar ou interagir com os próprios chamados."
                );
            }
            return;
        }
        if (principal.getRole() == Role.TECNICO) {
            boolean assignedToMe = ticket.getTechnician() != null
                    && ticket.getTechnician().getId().equals(principal.getId());
            boolean inMyQueue = principal.getAssignedQueueIds().contains(ticket.getCategory().getId());
            if (!assignedToMe && !inMyQueue) {
                throw new ForbiddenOperationException(
                        "Acesso negado: chamado pertence a uma fila de atendimento não vinculada a este técnico."
                );
            }
        }
    }

    private void assertTechnicianOrAdmin(CustomUserDetails principal, String message) {
        if (principal.getRole() == Role.SOLICITANTE) {
            throw new ForbiddenOperationException(message);
        }
    }

    private void assertNotTerminal(Ticket ticket) {
        if (ticket.getStatus().isTerminal()) {
            throw new BusinessRuleException(
                    "Operação não permitida: o chamado encontra-se encerrado com status " + ticket.getStatus() + "."
            );
        }
    }

    private void autoAssignIfUnassigned(Ticket ticket, User actor, CustomUserDetails principal) {
        if (ticket.getTechnician() == null && principal.getRole() == Role.TECNICO) {
            ticket.setTechnician(actor);
            recordAudit(ticket, actor, AuditField.TECHNICIAN, "NÃO_ATRIBUÍDO", actor.getName(), "Assumido ao iniciar atendimento");
        }
    }

    private void validateReopenWindow(Ticket ticket, LocalDateTime now) {
        long windowHours = properties.getTicket().getReopenWindowHours();
        if (ticket.getResolvedAt() != null) {
            Duration sinceResolved = Duration.between(ticket.getResolvedAt(), now);
            if (sinceResolved.compareTo(Duration.ofHours(windowHours)) > 0) {
                throw new BusinessRuleException(
                        "Prazo máximo para reabertura (" + windowHours + "h após a resolução) expirado. Abra um novo chamado."
                );
            }
        }
    }

    private User resolveAssignableTechnician(Long technicianId) {
        User tech = findUserOrThrow(technicianId);
        if (!tech.isActive()) {
            throw new BusinessRuleException("Não é possível atribuir chamado a um usuário inativo.");
        }
        if (tech.getRole() != Role.TECNICO && tech.getRole() != Role.ADMIN) {
            throw new BusinessRuleException("O responsável técnico deve possuir perfil TECNICO ou ADMIN.");
        }
        return tech;
    }

    private Ticket findTicketOrThrow(Long id) {
        return ticketRepository.findByIdWithDetails(id)
                .orElseThrow(() -> new ResourceNotFoundException("Chamado não encontrado com ID: " + id));
    }

    private User findUserOrThrow(Long id) {
        return userRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Usuário não encontrado com ID: " + id));
    }

    private String generateUniqueTicketCode(int year) {
        Long seq = jdbcTemplate.queryForObject("SELECT nextval('ticket_code_seq')", Long.class);
        long value = seq != null ? seq : 1L;
        return String.format("CHM-%d-%04d", year, value);
    }

    private void recordAudit(Ticket ticket,
                             User actor,
                             AuditField field,
                             String oldValue,
                             String newValue,
                             String justification) {
        TicketAuditLog log = new TicketAuditLog();
        log.setTicket(ticket);
        log.setChangedBy(actor);
        log.setFieldName(field);
        log.setOldValue(oldValue);
        log.setNewValue(newValue);
        log.setJustification(justification);
        log.setChangedAt(LocalDateTime.now(clock));
        auditLogRepository.save(log);
    }

    private BusinessRuleException invalidTransition(TicketStatus from, TicketStatus to) {
        return new BusinessRuleException("Transição de status não permitida pelo fluxo ITIL: " + from + " -> " + to + ".");
    }

    private String trimOrNull(String input) {
        if (input == null || input.isBlank()) {
            return null;
        }
        return input.trim();
    }

    public TicketSummaryResponse toSummaryResponse(Ticket t) {
        User tech = t.getTechnician();
        Asset asset = t.getAsset();
        return new TicketSummaryResponse(
                t.getId(),
                t.getCode(),
                t.getTitle(),
                t.getPriority(),
                t.getStatus(),
                t.getRequester().getId(),
                t.getRequester().getName(),
                t.getRequester().getDepartment(),
                tech != null ? tech.getId() : null,
                tech != null ? tech.getName() : null,
                t.getCategory().getId(),
                t.getCategory().getName(),
                t.getCategory().getQueueCode(),
                asset != null ? asset.getId() : null,
                asset != null ? asset.getAssetTag() : null,
                asset != null ? asset.getHostname() : null,
                t.getOpenedAt(),
                t.getResolvedAt(),
                t.getClosedAt(),
                slaService.evaluate(t)
        );
    }

    private TicketDetailResponse buildDetailResponse(Ticket t, CustomUserDetails principal) {
        List<TicketComment> rawComments = principal.getRole() == Role.SOLICITANTE
                ? commentRepository.findPublicByTicketId(t.getId())
                : commentRepository.findAllByTicketId(t.getId());
        List<CommentResponse> comments = rawComments.stream().map(this::toCommentResponse).toList();
        List<AuditLogResponse> audits = auditLogRepository.findByTicketIdOrderByChangedAtAsc(t.getId()).stream()
                .map(this::toAuditResponse)
                .toList();

        User tech = t.getTechnician();
        Asset asset = t.getAsset();
        return new TicketDetailResponse(
                t.getId(),
                t.getCode(),
                t.getTitle(),
                t.getDescription(),
                t.getPriority(),
                t.getStatus(),
                t.getResolutionSummary(),
                t.getCancellationReason(),
                t.getRequester().getId(),
                t.getRequester().getName(),
                t.getRequester().getEmail(),
                t.getRequester().getDepartment(),
                tech != null ? tech.getId() : null,
                tech != null ? tech.getName() : null,
                t.getCategory().getId(),
                t.getCategory().getName(),
                t.getCategory().getQueueCode(),
                asset != null ? asset.getId() : null,
                asset != null ? asset.getAssetTag() : null,
                asset != null ? asset.getHostname() : null,
                t.getOpenedAt(),
                t.getFirstResponseAt(),
                t.getResolvedAt(),
                t.getClosedAt(),
                t.getCancelledAt(),
                t.getUpdatedAt(),
                slaService.evaluate(t),
                comments,
                audits
        );
    }

    private CommentResponse toCommentResponse(TicketComment c) {
        return new CommentResponse(
                c.getId(),
                c.getAuthor().getId(),
                c.getAuthor().getName(),
                c.getAuthor().getRole(),
                c.getContent(),
                c.isInternalNote(),
                c.getCreatedAt()
        );
    }

    private AuditLogResponse toAuditResponse(TicketAuditLog a) {
        return new AuditLogResponse(
                a.getId(),
                a.getChangedBy().getId(),
                a.getChangedBy().getName(),
                a.getChangedBy().getRole(),
                a.getFieldName(),
                a.getOldValue(),
                a.getNewValue(),
                a.getJustification(),
                a.getChangedAt()
        );
    }
}
