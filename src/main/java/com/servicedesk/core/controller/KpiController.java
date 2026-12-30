package com.servicedesk.core.controller;

import com.servicedesk.core.dto.KpiDtos.KpiSummaryResponse;
import com.servicedesk.core.dto.TicketDtos.TicketSummaryResponse;
import com.servicedesk.core.security.CustomUserDetails;
import com.servicedesk.core.service.KpiService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/kpis")
@Tag(name = "6. SLA e Painel de KPIs", description = "Indicadores gerenciais de Service Desk, MTTR, cumprimento de SLA e alertas")
public class KpiController {

    private final KpiService kpiService;

    public KpiController(KpiService kpiService) {
        this.kpiService = kpiService;
    }

    @GetMapping("/summary")
    @Operation(summary = "Resumo gerencial completo: volume por status/prioridade/fila/técnico, taxa de SLA e MTTR (ADMIN)")
    public ResponseEntity<KpiSummaryResponse> getSummary() {
        return ResponseEntity.ok(kpiService.getManagerialSummary());
    }

    @GetMapping("/sla-alerts")
    @Operation(summary = "Lista chamados ativos com SLA VENCIDO ou EM_RISCO (< 2h restantes) ordenados por criticidade (ADMIN e TECNICO)")
    public ResponseEntity<List<TicketSummaryResponse>> getSlaAlerts(
            @AuthenticationPrincipal CustomUserDetails principal) {
        return ResponseEntity.ok(kpiService.listSlaAlerts(principal));
    }
}
