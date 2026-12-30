package com.servicedesk.core.repository;

import com.servicedesk.core.domain.entity.TicketAuditLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface TicketAuditLogRepository extends JpaRepository<TicketAuditLog, Long> {

    @Query("""
            SELECT a FROM TicketAuditLog a
            JOIN FETCH a.changedBy
            WHERE a.ticket.id = :ticketId
            ORDER BY a.changedAt ASC
            """)
    List<TicketAuditLog> findByTicketIdOrderByChangedAtAsc(@Param("ticketId") Long ticketId);
}
