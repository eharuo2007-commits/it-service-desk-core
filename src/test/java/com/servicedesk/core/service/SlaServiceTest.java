package com.servicedesk.core.service;

import com.servicedesk.core.config.ServiceDeskProperties;
import com.servicedesk.core.domain.entity.Category;
import com.servicedesk.core.domain.entity.Ticket;
import com.servicedesk.core.domain.enums.SlaStatus;
import com.servicedesk.core.domain.enums.TicketStatus;
import com.servicedesk.core.dto.TicketDtos.SlaInfoResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

class SlaServiceTest {

    private ServiceDeskProperties properties;
    private Clock fixedClock;
    private SlaService slaService;
    private Category networkCategory;

    @BeforeEach
    void setUp() {
        properties = new ServiceDeskProperties();
        properties.getSla().setRiskThresholdMinutes(120); // 2h para EM_RISCO
        fixedClock = Clock.fixed(Instant.parse("2026-06-15T10:00:00Z"), ZoneOffset.UTC);
        slaService = new SlaService(fixedClock, properties);

        networkCategory = new Category();
        networkCategory.setId(1L);
        networkCategory.setName("Rede e VPN");
        networkCategory.setQueueCode("FILA-NET");
        networkCategory.setSlaFirstResponseHours(1);
        networkCategory.setSlaResolutionHours(4);
    }

    @Test
    @DisplayName("Deve calcular prazos iniciais de SLA e transitar entre NO_PRAZO, EM_RISCO e VENCIDO")
    void shouldEvaluateSlaProgressionCorrectly() {
        LocalDateTime openedAt = LocalDateTime.of(2026, 6, 15, 10, 0);
        Ticket ticket = new Ticket();
        ticket.setStatus(TicketStatus.EM_ATENDIMENTO);
        ticket.setOpenedAt(openedAt);
        ticket.setFirstResponseAt(openedAt.plusMinutes(20)); // respondeu dentro de 1h
        slaService.applyInitialDeadlines(ticket, networkCategory);

        assertThat(ticket.getFirstResponseDueAt()).isEqualTo(LocalDateTime.of(2026, 6, 15, 11, 0));
        assertThat(ticket.getResolutionDueAt()).isEqualTo(LocalDateTime.of(2026, 6, 15, 14, 0));

        // 11:00 -> faltam 3h (180 min) -> NO_PRAZO
        SlaInfoResponse at11h = slaService.evaluateAt(ticket, LocalDateTime.of(2026, 6, 15, 11, 0));
        assertThat(at11h.slaStatus()).isEqualTo(SlaStatus.NO_PRAZO);
        assertThat(at11h.remainingResolutionMinutes()).isEqualTo(180L);

        // 12:30 -> faltam 90 min (<= 120 min) -> EM_RISCO
        SlaInfoResponse at12h30 = slaService.evaluateAt(ticket, LocalDateTime.of(2026, 6, 15, 12, 30));
        assertThat(at12h30.slaStatus()).isEqualTo(SlaStatus.EM_RISCO);
        assertThat(at12h30.remainingResolutionMinutes()).isEqualTo(90L);

        // 14:15 -> passou 15 min do prazo -> VENCIDO
        SlaInfoResponse at14h15 = slaService.evaluateAt(ticket, LocalDateTime.of(2026, 6, 15, 14, 15));
        assertThat(at14h15.slaStatus()).isEqualTo(SlaStatus.VENCIDO);
        assertThat(at14h15.remainingResolutionMinutes()).isEqualTo(-15L);
    }

    @Test
    @DisplayName("Deve pausar o relógio de SLA em AGUARDANDO_USUARIO e prorrogar o vencimento ao retomar")
    void shouldPauseSlaInAwaitingUserAndExtendDeadlineOnResume() {
        LocalDateTime openedAt = LocalDateTime.of(2026, 6, 15, 8, 0);
        Ticket ticket = new Ticket();
        ticket.setStatus(TicketStatus.EM_ATENDIMENTO);
        ticket.setOpenedAt(openedAt);
        ticket.setFirstResponseAt(openedAt.plusMinutes(15));
        slaService.applyInitialDeadlines(ticket, networkCategory); // vencimento inicial: 12:00

        // Às 09:00 (faltando 3h = 180 min) técnico pausa aguardando usuário
        LocalDateTime pauseAt = LocalDateTime.of(2026, 6, 15, 9, 0);
        ticket.setStatus(TicketStatus.AGUARDANDO_USUARIO);
        slaService.pauseSla(ticket, pauseAt);

        // Durante a pausa, às 14:00 (5h depois!), o chamado NÃO pode vencer — deve seguir PAUSADO com 180 min congelados
        SlaInfoResponse duringPause = slaService.evaluateAt(ticket, LocalDateTime.of(2026, 6, 15, 14, 0));
        assertThat(duringPause.slaStatus()).isEqualTo(SlaStatus.PAUSADO);
        assertThat(duringPause.paused()).isTrue();
        assertThat(duringPause.remainingResolutionMinutes()).isEqualTo(180L);
        assertThat(duringPause.totalPausedMinutes()).isEqualTo(300L);

        // Às 14:00 usuário responde e atendimento é retomado (5 horas de pausa)
        LocalDateTime resumeAt = LocalDateTime.of(2026, 6, 15, 14, 0);
        slaService.resumeSlaIfPaused(ticket, resumeAt);
        ticket.setStatus(TicketStatus.EM_ATENDIMENTO);

        // Novo vencimento deslocado de 12:00 para 17:00 (+5h)
        assertThat(ticket.getSlaPausedAt()).isNull();
        assertThat(ticket.getTotalPausedSeconds()).isEqualTo(5 * 3600L);
        assertThat(ticket.getResolutionDueAt()).isEqualTo(LocalDateTime.of(2026, 6, 15, 17, 0));

        SlaInfoResponse afterResume = slaService.evaluateAt(ticket, LocalDateTime.of(2026, 6, 15, 14, 30));
        assertThat(afterResume.slaStatus()).isEqualTo(SlaStatus.NO_PRAZO);
        assertThat(afterResume.remainingResolutionMinutes()).isEqualTo(150L);

        // Resolvido às 16:00 -> tempo bruto 8h, pausa 5h => MTTR líquido = 3.0h (CUMPRIDO)
        ticket.setStatus(TicketStatus.RESOLVIDO);
        ticket.setResolvedAt(LocalDateTime.of(2026, 6, 15, 16, 0));
        SlaInfoResponse resolvedEval = slaService.evaluateAt(ticket, LocalDateTime.of(2026, 6, 15, 16, 5));
        assertThat(resolvedEval.slaStatus()).isEqualTo(SlaStatus.CUMPRIDO);
        assertThat(slaService.calculateEffectiveResolutionHours(ticket)).isEqualTo(3.0);
    }
}
