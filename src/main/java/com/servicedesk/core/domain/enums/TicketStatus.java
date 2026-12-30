package com.servicedesk.core.domain.enums;

public enum TicketStatus {
    ABERTO,
    EM_ATENDIMENTO,
    AGUARDANDO_USUARIO,
    RESOLVIDO,
    FECHADO,
    CANCELADO;

    public boolean isTerminal() {
        return this == FECHADO || this == CANCELADO;
    }

    public boolean isCompletedOrClosed() {
        return this == RESOLVIDO || this == FECHADO || this == CANCELADO;
    }
}
