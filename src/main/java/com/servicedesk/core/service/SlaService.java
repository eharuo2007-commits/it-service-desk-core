package com.servicedesk.core.service;

import com.servicedesk.core.config.ServiceDeskProperties;
import com.servicedesk.core.domain.entity.Category;
import com.servicedesk.core.domain.entity.Ticket;
import com.servicedesk.core.domain.enums.SlaStatus;
import com.servicedesk.core.domain.enums.TicketStatus;
import com.servicedesk.core.dto.TicketDtos.SlaInfoResponse;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;

@Service
public class SlaService {

    private final Clock clock;
    private final ServiceDeskProperties properties;

    public SlaService(Clock clock, ServiceDeskProperties properties) {
        this.clock = clock;
        this.properties = properties;
    }

    public void applyInitialDeadlines(Ticket ticket, Category category) {
        LocalDateTime openedAt = ticket.getOpenedAt();
        ticket.setFirstResponseDueAt(openedAt.plusHours(category.getSlaFirstResponseHours()));
        ticket.setResolutionDueAt(openedAt.plusHours(category.getSlaResolutionHours()));
    }

    public void pauseSla(Ticket ticket, LocalDateTime pauseInstant) {
        if (ticket.getSlaPausedAt() == null) {
            ticket.setSlaPausedAt(pauseInstant);
        }
    }

    public void resumeSlaIfPaused(Ticket ticket, LocalDateTime resumeInstant) {
        if (ticket.getSlaPausedAt() == null) {
            return;
        }
        long pausedSeconds = Math.max(0L, Duration.between(ticket.getSlaPausedAt(), resumeInstant).getSeconds());
        ticket.setTotalPausedSeconds(ticket.getTotalPausedSeconds() + pausedSeconds);
        ticket.setResolutionDueAt(ticket.getResolutionDueAt().plusSeconds(pausedSeconds));
        if (ticket.getFirstResponseAt() == null) {
            ticket.setFirstResponseDueAt(ticket.getFirstResponseDueAt().plusSeconds(pausedSeconds));
        }
        ticket.setSlaPausedAt(null);
    }

    public void shiftDeadlinesOnReopen(Ticket ticket, LocalDateTime previousResolvedAt, LocalDateTime reopenInstant) {
        if (previousResolvedAt == null) {
            return;
        }
        long validationIdleSeconds = Math.max(0L, Duration.between(previousResolvedAt, reopenInstant).getSeconds());
        ticket.setTotalPausedSeconds(ticket.getTotalPausedSeconds() + validationIdleSeconds);
        ticket.setResolutionDueAt(ticket.getResolutionDueAt().plusSeconds(validationIdleSeconds));
    }

    public SlaInfoResponse evaluate(Ticket ticket) {
        return evaluateAt(ticket, LocalDateTime.now(clock));
    }

    public SlaInfoResponse evaluateAt(Ticket ticket, LocalDateTime now) {
        boolean currentlyPaused = ticket.getStatus() == TicketStatus.AGUARDANDO_USUARIO && ticket.getSlaPausedAt() != null;
        long activePauseSeconds = currentlyPaused && now.isAfter(ticket.getSlaPausedAt())
                ? Duration.between(ticket.getSlaPausedAt(), now).getSeconds()
                : 0L;

        LocalDateTime effectiveResolutionDue = ticket.getResolutionDueAt().plusSeconds(activePauseSeconds);
        LocalDateTime effectiveFirstResponseDue = ticket.getFirstResponseAt() == null
                ? ticket.getFirstResponseDueAt().plusSeconds(activePauseSeconds)
                : ticket.getFirstResponseDueAt();
        long totalPausedMinutes = (ticket.getTotalPausedSeconds() + activePauseSeconds) / 60L;

        boolean firstResponseMet;
        if (ticket.getFirstResponseAt() != null) {
            firstResponseMet = !ticket.getFirstResponseAt().isAfter(ticket.getFirstResponseDueAt());
        } else if (ticket.getStatus() == TicketStatus.CANCELADO) {
            firstResponseMet = true;
        } else if (currentlyPaused) {
            firstResponseMet = !ticket.getSlaPausedAt().isAfter(ticket.getFirstResponseDueAt());
        } else {
            firstResponseMet = !now.isAfter(effectiveFirstResponseDue);
        }

        if (ticket.getStatus() == TicketStatus.CANCELADO) {
            return new SlaInfoResponse(
                    SlaStatus.CANCELADO,
                    firstResponseMet,
                    effectiveFirstResponseDue,
                    effectiveResolutionDue,
                    false,
                    totalPausedMinutes,
                    null
            );
        }

        if (ticket.getStatus() == TicketStatus.RESOLVIDO || ticket.getStatus() == TicketStatus.FECHADO) {
            LocalDateTime resolvedRef = ticket.getResolvedAt() != null ? ticket.getResolvedAt() : now;
            boolean resolutionMet = !resolvedRef.isAfter(ticket.getResolutionDueAt());
            long diffMinutes = Duration.between(resolvedRef, ticket.getResolutionDueAt()).toMinutes();
            return new SlaInfoResponse(
                    resolutionMet ? SlaStatus.CUMPRIDO : SlaStatus.VENCIDO,
                    firstResponseMet,
                    effectiveFirstResponseDue,
                    ticket.getResolutionDueAt(),
                    false,
                    ticket.getTotalPausedSeconds() / 60L,
                    diffMinutes
            );
        }

        if (currentlyPaused) {
            boolean breachedBeforePause = ticket.getSlaPausedAt().isAfter(ticket.getResolutionDueAt())
                    || (ticket.getFirstResponseAt() == null && ticket.getSlaPausedAt().isAfter(ticket.getFirstResponseDueAt()));
            long frozenRemainingMinutes = Duration.between(ticket.getSlaPausedAt(), ticket.getResolutionDueAt()).toMinutes();
            return new SlaInfoResponse(
                    breachedBeforePause ? SlaStatus.VENCIDO : SlaStatus.PAUSADO,
                    firstResponseMet,
                    effectiveFirstResponseDue,
                    effectiveResolutionDue,
                    true,
                    totalPausedMinutes,
                    frozenRemainingMinutes
            );
        }

        long remainingMinutes = Duration.between(now, effectiveResolutionDue).toMinutes();
        boolean breached = now.isAfter(effectiveResolutionDue)
                || (ticket.getFirstResponseAt() == null && now.isAfter(effectiveFirstResponseDue));

        SlaStatus slaStatus;
        if (breached) {
            slaStatus = SlaStatus.VENCIDO;
        } else if (remainingMinutes <= properties.getSla().getRiskThresholdMinutes()) {
            slaStatus = SlaStatus.EM_RISCO;
        } else {
            slaStatus = SlaStatus.NO_PRAZO;
        }

        return new SlaInfoResponse(
                slaStatus,
                firstResponseMet,
                effectiveFirstResponseDue,
                effectiveResolutionDue,
                false,
                totalPausedMinutes,
                remainingMinutes
        );
    }

    public double calculateEffectiveResolutionHours(Ticket ticket) {
        if (ticket.getResolvedAt() == null) {
            return 0.0;
        }
        long grossSeconds = Math.max(0L, Duration.between(ticket.getOpenedAt(), ticket.getResolvedAt()).getSeconds());
        long netSeconds = Math.max(0L, grossSeconds - ticket.getTotalPausedSeconds());
        return netSeconds / 3600.0;
    }
}
