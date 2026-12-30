package com.servicedesk.core.service;

import com.servicedesk.core.config.ServiceDeskProperties;
import com.servicedesk.core.domain.entity.Category;
import com.servicedesk.core.domain.entity.Ticket;
import com.servicedesk.core.domain.entity.TicketAuditLog;
import com.servicedesk.core.domain.entity.User;
import com.servicedesk.core.domain.enums.AuditField;
import com.servicedesk.core.domain.enums.Role;
import com.servicedesk.core.domain.enums.TicketPriority;
import com.servicedesk.core.domain.enums.TicketStatus;
import com.servicedesk.core.dto.TicketDtos.UpdateTicketStatusRequest;
import com.servicedesk.core.exception.BusinessRuleException;
import com.servicedesk.core.repository.*;
import com.servicedesk.core.security.CustomUserDetails;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class TicketLifecycleServiceTest {

    @Mock private TicketRepository ticketRepository;
    @Mock private UserRepository userRepository;
    @Mock private CategoryRepository categoryRepository;
    @Mock private AssetRepository assetRepository;
    @Mock private TicketCommentRepository commentRepository;
    @Mock private TicketAuditLogRepository auditLogRepository;
    @Mock private JdbcTemplate jdbcTemplate;

    private TicketService ticketService;
    private Clock fixedClock;
    private User requester;
    private User technician;
    private Category category;

    @BeforeEach
    void setUp() {
        ServiceDeskProperties props = new ServiceDeskProperties();
        props.getTicket().setReopenWindowHours(48);
        props.getSla().setRiskThresholdMinutes(120);

        fixedClock = Clock.fixed(Instant.parse("2026-07-10T15:00:00Z"), ZoneOffset.UTC);
        SlaService slaService = new SlaService(fixedClock, props);

        ticketService = new TicketService(
                ticketRepository,
                userRepository,
                categoryRepository,
                assetRepository,
                commentRepository,
                auditLogRepository,
                slaService,
                props,
                jdbcTemplate,
                fixedClock
        );

        category = new Category();
        category.setId(10L);
        category.setName("Hardware");
        category.setQueueCode("FILA-HW");
        category.setSlaFirstResponseHours(2);
        category.setSlaResolutionHours(8);
        category.setActive(true);

        requester = new User();
        requester.setId(100L);
        requester.setName("Solicitante Teste");
        requester.setEmail("solicitante@corp.local");
        requester.setDepartment("RH");
        requester.setRole(Role.SOLICITANTE);
        requester.setActive(true);

        technician = new User();
        technician.setId(200L);
        technician.setName("Técnico N2");
        technician.setEmail("tecnico@corp.local");
        technician.setDepartment("TI");
        technician.setRole(Role.TECNICO);
        technician.setActive(true);
        technician.setAssignedQueues(Set.of(category));
    }

    private Ticket sampleTicket(TicketStatus status) {
        LocalDateTime opened = LocalDateTime.of(2026, 7, 10, 10, 0);
        Ticket t = new Ticket();
        t.setId(1L);
        t.setCode("CHM-2026-0050");
        t.setTitle("Falha em SSD NVMe");
        t.setDescription("Notebook apresentando tela azul ao iniciar sistema operacional.");
        t.setRequester(requester);
        t.setTechnician(technician);
        t.setCategory(category);
        t.setPriority(TicketPriority.ALTA);
        t.setStatus(status);
        t.setOpenedAt(opened);
        t.setFirstResponseDueAt(opened.plusHours(2));
        t.setResolutionDueAt(opened.plusHours(8));
        t.setUpdatedAt(opened);
        return t;
    }

    @Test
    @DisplayName("Deve impedir transição para RESOLVIDO quando resumo da solução não for informado")
    void shouldRejectResolveWithoutSolutionSummary() {
        Ticket ticket = sampleTicket(TicketStatus.EM_ATENDIMENTO);
        when(ticketRepository.findByIdWithDetails(1L)).thenReturn(Optional.of(ticket));
        when(userRepository.findById(200L)).thenReturn(Optional.of(technician));

        CustomUserDetails techPrincipal = new CustomUserDetails(technician);
        UpdateTicketStatusRequest request = new UpdateTicketStatusRequest(TicketStatus.RESOLVIDO, "   ", null);

        assertThatThrownBy(() -> ticketService.transitionStatus(1L, request, techPrincipal))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("resumo da solução");

        verify(ticketRepository, never()).save(any());
    }

    @Test
    @DisplayName("Deve impedir transição direta para FECHADO quando o chamado não estiver RESOLVIDO")
    void shouldRejectCloseBeforeResolved() {
        Ticket ticket = sampleTicket(TicketStatus.EM_ATENDIMENTO);
        when(ticketRepository.findByIdWithDetails(1L)).thenReturn(Optional.of(ticket));
        when(userRepository.findById(200L)).thenReturn(Optional.of(technician));

        CustomUserDetails techPrincipal = new CustomUserDetails(technician);
        UpdateTicketStatusRequest request = new UpdateTicketStatusRequest(TicketStatus.FECHADO, null, "Fechar direto");

        assertThatThrownBy(() -> ticketService.transitionStatus(1L, request, techPrincipal))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("só pode ser FECHADO após estar RESOLVIDO");
    }

    @Test
    @DisplayName("Deve exigir justificativa obrigatória ao cancelar chamado")
    void shouldRequireJustificationOnCancel() {
        Ticket ticket = sampleTicket(TicketStatus.ABERTO);
        when(ticketRepository.findByIdWithDetails(1L)).thenReturn(Optional.of(ticket));
        when(userRepository.findById(100L)).thenReturn(Optional.of(requester));

        CustomUserDetails reqPrincipal = new CustomUserDetails(requester);
        UpdateTicketStatusRequest request = new UpdateTicketStatusRequest(TicketStatus.CANCELADO, null, "");

        assertThatThrownBy(() -> ticketService.transitionStatus(1L, request, reqPrincipal))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("justificativa para cancelar");
    }

    @Test
    @DisplayName("Deve impedir reabertura fora da janela de 48h ou sem justificativa, e permitir dentro do prazo com log")
    void shouldEnforceReopenWindowAndAuditJustification() {
        Ticket expiredTicket = sampleTicket(TicketStatus.RESOLVIDO);
        // Resolvido 60 horas antes do fixedClock (2026-07-10T15:00)
        expiredTicket.setResolvedAt(LocalDateTime.of(2026, 7, 8, 3, 0));

        when(ticketRepository.findByIdWithDetails(1L)).thenReturn(Optional.of(expiredTicket));
        when(userRepository.findById(100L)).thenReturn(Optional.of(requester));

        CustomUserDetails reqPrincipal = new CustomUserDetails(requester);

        // 1. Sem justificativa -> falha
        assertThatThrownBy(() -> ticketService.transitionStatus(
                1L,
                new UpdateTicketStatusRequest(TicketStatus.EM_ATENDIMENTO, null, " "),
                reqPrincipal
        )).isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("justificativa obrigatória");

        // 2. Com justificativa, porém fora da janela de 48h -> falha
        assertThatThrownBy(() -> ticketService.transitionStatus(
                1L,
                new UpdateTicketStatusRequest(TicketStatus.EM_ATENDIMENTO, null, "Problema voltou a ocorrer"),
                reqPrincipal
        )).isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("Prazo máximo para reabertura");

        // 3. Dentro do prazo (resolvido há 4 horas) -> reabre e grava evento REOPEN na auditoria
        Ticket recentResolved = sampleTicket(TicketStatus.RESOLVIDO);
        recentResolved.setResolvedAt(LocalDateTime.of(2026, 7, 10, 11, 0));
        when(ticketRepository.findByIdWithDetails(1L)).thenReturn(Optional.of(recentResolved));
        when(commentRepository.findPublicByTicketId(1L)).thenReturn(List.of());
        when(auditLogRepository.findByTicketIdOrderByChangedAtAsc(1L)).thenReturn(List.of());

        ticketService.transitionStatus(
                1L,
                new UpdateTicketStatusRequest(TicketStatus.EM_ATENDIMENTO, null, "Instabilidade retornou após reboot"),
                reqPrincipal
        );

        assertThat(recentResolved.getStatus()).isEqualTo(TicketStatus.EM_ATENDIMENTO);
        assertThat(recentResolved.getResolvedAt()).isNull();

        ArgumentCaptor<TicketAuditLog> auditCaptor = ArgumentCaptor.forClass(TicketAuditLog.class);
        verify(auditLogRepository).save(auditCaptor.capture());
        assertThat(auditCaptor.getValue().getFieldName()).isEqualTo(AuditField.REOPEN);
        assertThat(auditCaptor.getValue().getJustification()).isEqualTo("Instabilidade retornou após reboot");
    }
}
