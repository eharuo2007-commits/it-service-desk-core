package com.servicedesk.core.dto;

import com.servicedesk.core.domain.enums.TicketPriority;
import com.servicedesk.core.domain.enums.TicketStatus;

import java.util.List;
import java.util.Map;

public final class KpiDtos {

    private KpiDtos() {
    }

    public record ActiveSlaBreakdown(
            long noPrazo,
            long emRisco,
            long pausados,
            long vencidos
    ) {
    }

    public record CategoryVolumeMetric(
            String categoryName,
            String queueCode,
            long totalTickets
    ) {
    }

    public record TechnicianVolumeMetric(
            String technicianName,
            String technicianEmail,
            long assignedTickets,
            long resolvedTickets
    ) {
    }

    public record KpiSummaryResponse(
            long totalTickets,
            long openActiveTickets,
            long completedTickets,
            Map<TicketStatus, Long> ticketsByStatus,
            Map<TicketPriority, Long> activeTicketsByPriority,
            ActiveSlaBreakdown activeSlaBreakdown,
            double slaResolutionCompliancePercent,
            double slaFirstResponseCompliancePercent,
            double mttrHours,
            List<CategoryVolumeMetric> volumeByCategory,
            List<TechnicianVolumeMetric> volumeByTechnician
    ) {
    }
}
