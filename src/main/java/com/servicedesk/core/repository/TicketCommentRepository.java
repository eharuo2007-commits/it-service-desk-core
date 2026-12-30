package com.servicedesk.core.repository;

import com.servicedesk.core.domain.entity.TicketComment;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface TicketCommentRepository extends JpaRepository<TicketComment, Long> {

    @Query("""
            SELECT c FROM TicketComment c
            JOIN FETCH c.author
            WHERE c.ticket.id = :ticketId
            ORDER BY c.createdAt ASC, c.id ASC
            """)
    List<TicketComment> findAllByTicketId(@Param("ticketId") Long ticketId);

    @Query("""
            SELECT c FROM TicketComment c
            JOIN FETCH c.author
            WHERE c.ticket.id = :ticketId
              AND c.internalNote = false
            ORDER BY c.createdAt ASC, c.id ASC
            """)
    List<TicketComment> findPublicByTicketId(@Param("ticketId") Long ticketId);

    @Query(
            value = """
                    SELECT c FROM TicketComment c
                    JOIN FETCH c.author
                    WHERE c.ticket.id = :ticketId
                    ORDER BY c.createdAt ASC, c.id ASC
                    """,
            countQuery = "SELECT COUNT(c) FROM TicketComment c WHERE c.ticket.id = :ticketId"
    )
    Page<TicketComment> findAllByTicketIdPaged(@Param("ticketId") Long ticketId, Pageable pageable);

    @Query(
            value = """
                    SELECT c FROM TicketComment c
                    JOIN FETCH c.author
                    WHERE c.ticket.id = :ticketId
                      AND c.internalNote = false
                    ORDER BY c.createdAt ASC, c.id ASC
                    """,
            countQuery = "SELECT COUNT(c) FROM TicketComment c WHERE c.ticket.id = :ticketId AND c.internalNote = false"
    )
    Page<TicketComment> findPublicByTicketIdPaged(@Param("ticketId") Long ticketId, Pageable pageable);

    @Query("""
            SELECT c FROM TicketComment c
            JOIN FETCH c.author
            JOIN FETCH c.ticket
            WHERE c.id = :messageId
              AND c.ticket.id = :ticketId
            """)
    Optional<TicketComment> findByIdAndTicketId(@Param("messageId") Long messageId,
                                                @Param("ticketId") Long ticketId);
}
