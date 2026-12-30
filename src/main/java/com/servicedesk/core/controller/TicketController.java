package com.servicedesk.core.controller;

import com.servicedesk.core.domain.enums.SlaStatus;
import com.servicedesk.core.domain.enums.TicketPriority;
import com.servicedesk.core.domain.enums.TicketStatus;
import com.servicedesk.core.dto.TicketDtos.*;
import com.servicedesk.core.security.CustomUserDetails;
import com.servicedesk.core.service.TicketService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/tickets")
@Tag(name = "5. Chamados (Service Desk)", description = "Ciclo de vida ITIL, comentários públicos/internos e trilha de auditoria")
public class TicketController {

    private final TicketService ticketService;

    public TicketController(TicketService ticketService) {
        this.ticketService = ticketService;
    }

    @GetMapping
    @Operation(summary = "Lista chamados conforme escopo do perfil (SOLICITANTE: próprios; TECNICO: suas filas; ADMIN: todos)")
    public ResponseEntity<List<TicketSummaryResponse>> list(
            @RequestParam(required = false) TicketStatus status,
            @RequestParam(required = false) TicketPriority priority,
            @RequestParam(required = false) SlaStatus slaStatus,
            @RequestParam(required = false) Long categoryId,
            @AuthenticationPrincipal CustomUserDetails principal) {
        return ResponseEntity.ok(ticketService.listTickets(status, priority, slaStatus, categoryId, principal));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Consulta detalhes do chamado, SLA, comentários visíveis ao perfil e trilha de auditoria")
    public ResponseEntity<TicketDetailResponse> getById(
            @PathVariable Long id,
            @AuthenticationPrincipal CustomUserDetails principal) {
        return ResponseEntity.ok(ticketService.getTicketDetail(id, principal));
    }

    @PostMapping
    @Operation(summary = "Abre um novo chamado técnico com geração de código único e cálculo automático de SLA")
    public ResponseEntity<TicketDetailResponse> create(
            @Valid @RequestBody CreateTicketRequest request,
            @AuthenticationPrincipal CustomUserDetails principal) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ticketService.createTicket(request, principal));
    }

    @PatchMapping("/{id}/status")
    @Operation(summary = "Altera status do chamado respeitando matriz ITIL, pausa de SLA e auditoria")
    public ResponseEntity<TicketDetailResponse> transitionStatus(
            @PathVariable Long id,
            @Valid @RequestBody UpdateTicketStatusRequest request,
            @AuthenticationPrincipal CustomUserDetails principal) {
        return ResponseEntity.ok(ticketService.transitionStatus(id, request, principal));
    }

    @PatchMapping("/{id}/priority")
    @Operation(summary = "Reclassifica prioridade do chamado com log de auditoria (TECNICO e ADMIN)")
    public ResponseEntity<TicketDetailResponse> updatePriority(
            @PathVariable Long id,
            @Valid @RequestBody UpdateTicketPriorityRequest request,
            @AuthenticationPrincipal CustomUserDetails principal) {
        return ResponseEntity.ok(ticketService.updatePriority(id, request, principal));
    }

    @PatchMapping("/{id}/assign")
    @Operation(summary = "Atribui ou transfere técnico responsável pelo chamado com log de auditoria (TECNICO e ADMIN)")
    public ResponseEntity<TicketDetailResponse> assignTechnician(
            @PathVariable Long id,
            @Valid @RequestBody AssignTechnicianRequest request,
            @AuthenticationPrincipal CustomUserDetails principal) {
        return ResponseEntity.ok(ticketService.assignTechnician(id, request, principal));
    }

    @GetMapping("/{id}/comments")
    @Operation(summary = "Lista comentários do chamado (oculta notas técnicas internas para SOLICITANTE)")
    public ResponseEntity<List<CommentResponse>> listComments(
            @PathVariable Long id,
            @AuthenticationPrincipal CustomUserDetails principal) {
        return ResponseEntity.ok(ticketService.listComments(id, principal));
    }

    @PostMapping("/{id}/comments")
    @Operation(summary = "Adiciona comentário público ou nota técnica interna (flag internalNote restrita a TECNICO/ADMIN)")
    public ResponseEntity<CommentResponse> addComment(
            @PathVariable Long id,
            @Valid @RequestBody CreateCommentRequest request,
            @AuthenticationPrincipal CustomUserDetails principal) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ticketService.addComment(id, request, principal));
    }

    @GetMapping("/{id}/audit")
    @Operation(summary = "Lista eventos da trilha de auditoria do chamado")
    public ResponseEntity<List<AuditLogResponse>> listAuditLogs(
            @PathVariable Long id,
            @AuthenticationPrincipal CustomUserDetails principal) {
        return ResponseEntity.ok(ticketService.listAuditLogs(id, principal));
    }
}
