package com.servicedesk.core.service;

import com.servicedesk.core.domain.entity.Ticket;
import com.servicedesk.core.domain.enums.Role;
import com.servicedesk.core.exception.ForbiddenOperationException;
import com.servicedesk.core.exception.ResourceNotFoundException;
import com.servicedesk.core.repository.TicketRepository;
import com.servicedesk.core.security.CustomUserDetails;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Fonte única de verdade para autorização estrita do chat por chamado.
 *
 * Regras:
 *  - SOLICITANTE: apenas o dono do chamado (ticket.requester.id == userId).
 *  - TECNICO: apenas o técnico atualmente atribuído (ticket.technician != null && ticket.technician.id == userId).
 *  - ADMIN: acesso irrestrito de supervisão/auditoria.
 *  - Notas internas (internalNote = true): apenas TECNICO atribuído e ADMIN.
 */
@Service
public class ChatAccessService {

    private final TicketRepository ticketRepository;

    public ChatAccessService(TicketRepository ticketRepository) {
        this.ticketRepository = ticketRepository;
    }

    @Transactional(readOnly = true)
    public Ticket findTicketAndAssertCanAccessChat(Long ticketId, CustomUserDetails principal) {
        Ticket ticket = ticketRepository.findByIdWithDetails(ticketId)
                .orElseThrow(() -> new ResourceNotFoundException("Chamado não encontrado com ID: " + ticketId));
        assertCanAccessChat(ticket, principal);
        return ticket;
    }

    @Transactional(readOnly = true)
    public boolean canAccessChat(Long ticketId, CustomUserDetails principal, boolean internalChannel) {
        return ticketRepository.findByIdWithDetails(ticketId)
                .map(ticket -> internalChannel
                        ? isAssignedTechnicianOrAdmin(ticket, principal)
                        : isAssignedTechnicianOrRequesterOrAdmin(ticket, principal))
                .orElse(false);
    }

    public boolean isAssignedTechnicianOrRequesterOrAdmin(Ticket ticket, CustomUserDetails principal) {
        if (principal == null || ticket == null) {
            return false;
        }
        return switch (principal.getRole()) {
            case ADMIN -> true;
            case SOLICITANTE -> ticket.getRequester() != null
                    && ticket.getRequester().getId().equals(principal.getId());
            case TECNICO -> ticket.getTechnician() != null
                    && ticket.getTechnician().getId().equals(principal.getId());
        };
    }

    public boolean isAssignedTechnicianOrAdmin(Ticket ticket, CustomUserDetails principal) {
        if (principal == null || ticket == null) {
            return false;
        }
        return switch (principal.getRole()) {
            case ADMIN -> true;
            case TECNICO -> ticket.getTechnician() != null
                    && ticket.getTechnician().getId().equals(principal.getId());
            case SOLICITANTE -> false;
        };
    }

    public void assertCanAccessChat(Ticket ticket, CustomUserDetails principal) {
        if (!isAssignedTechnicianOrRequesterOrAdmin(ticket, principal)) {
            if (principal != null && principal.getRole() == Role.TECNICO) {
                throw new ForbiddenOperationException(
                        "Acesso ao chat negado: apenas o técnico atualmente atribuído ao chamado, o solicitante dono ou um administrador podem participar."
                );
            }
            throw new ForbiddenOperationException(
                    "Acesso ao chat negado: você não é participante autorizado deste chamado."
            );
        }
    }

    public void assertCanAccessInternalChat(Ticket ticket, CustomUserDetails principal) {
        if (!isAssignedTechnicianOrAdmin(ticket, principal)) {
            throw new ForbiddenOperationException(
                    "Acesso negado: o canal de notas técnicas internas é exclusivo do técnico atribuído e de administradores."
            );
        }
    }
}
