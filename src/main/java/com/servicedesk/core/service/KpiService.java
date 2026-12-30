package com.servicedesk.core.service;

import com.servicedesk.core.domain.entity.Ticket;
import com.servicedesk.core.domain.enums.Role;
import com.servicedesk.core.domain.enums.SlaStatus;
import com.servicedesk.core.domain.enums.TicketPriority;
import com.servicedesk.core.domain.enums.TicketStatus;
import com.servicedesk.core.dto.KpiDtos.*;
import com.servicedesk.core.dto.TicketDtos.SlaInfoResponse;
import com.servicedesk.core.dto.TicketDtos.TicketSummaryResponse;
import com.servicedesk.core.repository.TicketRepository;
import com.servicedesk.core.security.CustomUserDetails;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

@Service
public class KpiService {

    private final TicketRepository ticketRepository;
    private final SlaService slaService;
    private final TicketService ticketService;

    public KpiService(TicketRepository ticketRepository,
                      SlaService slaService,
                      TicketService ticketService) {
        this.ticketRepository = ticketRepository;
        this.slaService = slaService;
        this.ticketService = ticketService;
    }

    @Transactional(readOnly = true)
    public KpiSummaryResponse getManagerialSummary() {
        Map<TicketStatus, Long> byStatus = new EnumMap<>(TicketStatus.class);
        for (TicketStatus st : TicketStatus.values()) {
            byStatus.put(st, 0L);
        }
        long totalTickets = 0L;
        for (Object[] row : ticketRepository.countGroupedByStatus()) {
            TicketStatus st = (TicketStatus) row[0];
            long count = ((Number) row[1]).longValue();
            byStatus.put(st, count);
            totalTickets += count;
        }

        long openActiveTickets = byStatus.get(TicketStatus.ABERTO)
                + byStatus.get(TicketStatus.EM_ATENDIMENTO)
                + byStatus.get(TicketStatus.AGUARDANDO_USUARIO);
        long completedTickets = byStatus.get(TicketStatus.RESOLVIDO)
                + byStatus.get(TicketStatus.FECHADO);

        Map<TicketPriority, Long> activeByPriority = new EnumMap<>(TicketPriority.class);
        for (TicketPriority p : TicketPriority.values()) {
            activeByPriority.put(p, 0L);
        }
        for (Object[] row : ticketRepository.countActiveGroupedByPriority()) {
            TicketPriority p = (TicketPriority) row[0];
            long count = ((Number) row[1]).longValue();
            activeByPriority.put(p, count);
        }

        // Avaliação de SLA dos chamados em aberto/atendimento/espera
        List<Ticket> activeTickets = ticketRepository.findAllActiveForSlaAnalysis();
        long noPrazo = 0L;
        long emRisco = 0L;
        long pausados = 0L;
        long vencidos = 0L;
        for (Ticket t : activeTickets) {
            SlaInfoResponse sla = slaService.evaluate(t);
            switch (sla.slaStatus()) {
                case NO_PRAZO -> noPrazo++;
                case EM_RISCO -> emRisco++;
                case PAUSADO -> pausados++;
                case VENCIDO -> vencidos++;
                default -> { }
            }
        }

        // Cumprimento de SLA e MTTR (descontando tempo pausado em AGUARDANDO_USUARIO)
        List<Ticket> resolvedTickets = ticketRepository.findAllResolvedOrClosed();
        double slaResolutionCompliance = 100.0;
        double mttrHours = 0.0;
        if (!resolvedTickets.isEmpty()) {
            long withinSla = resolvedTickets.stream()
                    .filter(t -> !t.getResolvedAt().isAfter(t.getResolutionDueAt()))
                    .count();
            slaResolutionCompliance = round2((withinSla * 100.0) / resolvedTickets.size());

            double sumHours = resolvedTickets.stream()
                    .mapToDouble(slaService::calculateEffectiveResolutionHours)
                    .sum();
            mttrHours = round2(sumHours / resolvedTickets.size());
        }

        // Cumprimento de primeira resposta considerando chamados respondidos ou já vencidos sem resposta
        List<Ticket> allEvaluatedFirstResp = ticketRepository.findAllWithDetails().stream()
                .filter(t -> t.getStatus() != TicketStatus.CANCELADO)
                .filter(t -> t.getFirstResponseAt() != null || slaService.evaluate(t).slaStatus() == SlaStatus.VENCIDO)
                .toList();
        double slaFirstResponseCompliance = 100.0;
        if (!allEvaluatedFirstResp.isEmpty()) {
            long firstRespMet = allEvaluatedFirstResp.stream()
                    .filter(t -> t.getFirstResponseAt() != null && !t.getFirstResponseAt().isAfter(t.getFirstResponseDueAt()))
                    .count();
            slaFirstResponseCompliance = round2((firstRespMet * 100.0) / allEvaluatedFirstResp.size());
        }

        List<CategoryVolumeMetric> volumeByCategory = ticketRepository.countGroupedByCategory().stream()
                .map(r -> new CategoryVolumeMetric(
                        (String) r[0],
                        (String) r[1],
                        ((Number) r[2]).longValue()
                ))
                .toList();

        List<TechnicianVolumeMetric> volumeByTechnician = ticketRepository.countGroupedByTechnician().stream()
                .map(r -> new TechnicianVolumeMetric(
                        (String) r[0],
                        (String) r[1],
                        ((Number) r[2]).longValue(),
                        r[3] != null ? ((Number) r[3]).longValue() : 0L
                ))
                .toList();

        return new KpiSummaryResponse(
                totalTickets,
                openActiveTickets,
                completedTickets,
                byStatus,
                activeByPriority,
                new ActiveSlaBreakdown(noPrazo, emRisco, pausados, vencidos),
                slaResolutionCompliance,
                slaFirstResponseCompliance,
                mttrHours,
                volumeByCategory,
                volumeByTechnician
        );
    }

    @Transactional(readOnly = true)
    public List<TicketSummaryResponse> listSlaAlerts(CustomUserDetails principal) {
        return ticketRepository.findAllActiveForSlaAnalysis().stream()
                .filter(t -> principal.getRole() == Role.ADMIN
                        || (t.getTechnician() != null && t.getTechnician().getId().equals(principal.getId()))
                        || principal.getAssignedQueueIds().contains(t.getCategory().getId()))
                .map(ticketService::toSummaryResponse)
                .filter(dto -> dto.sla().slaStatus() == SlaStatus.VENCIDO || dto.sla().slaStatus() == SlaStatus.EM_RISCO)
                .sorted(Comparator
                        .comparingInt((TicketSummaryResponse dto) -> dto.sla().slaStatus() == SlaStatus.VENCIDO ? 0 : 1)
                        .thenComparingLong(dto -> dto.sla().remainingResolutionMinutes() != null
                                ? dto.sla().remainingResolutionMinutes()
                                : Long.MAX_VALUE))
                .toList();
    }

    private double round2(double value) {
        return Math.round(value * 100.0) / 100.0;
    }
}
