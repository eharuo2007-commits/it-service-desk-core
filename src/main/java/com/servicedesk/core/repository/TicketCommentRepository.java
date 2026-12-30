package com.servicedesk.core.repository;

import com.servicedesk.core.domain.entity.TicketComment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface TicketCommentRepository extends JpaRepository<TicketComment, Long> {

    @Query("""
            SELECT c FROM TicketComment c
            JOIN FETCH c.author
            WHERE c.ticket.id = :ticketId
            ORDER BY c.createdAt ASC
            """)
    List<TicketComment> findAllByTicketId(@Param("ticketId") Long ticketId);

    @Query("""
            SELECT c FROM TicketComment c
            JOIN FETCH c.author
            WHERE c.ticket.id = :ticketId
              AND c.internalNote = false
            ORDER BY c.createdAt ASC
            """)
    List<TicketComment> findPublicByTicketId(@Param("ticketId") Long ticketId);
}
