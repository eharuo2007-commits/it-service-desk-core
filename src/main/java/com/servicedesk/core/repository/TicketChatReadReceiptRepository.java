package com.servicedesk.core.repository;

import com.servicedesk.core.domain.entity.TicketChatReadReceipt;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface TicketChatReadReceiptRepository extends JpaRepository<TicketChatReadReceipt, Long> {

    @Query("""
            SELECT r FROM TicketChatReadReceipt r
            JOIN FETCH r.user
            LEFT JOIN FETCH r.lastReadMessage
            WHERE r.ticket.id = :ticketId
              AND r.user.id = :userId
            """)
    Optional<TicketChatReadReceipt> findByTicketIdAndUserId(@Param("ticketId") Long ticketId,
                                                            @Param("userId") Long userId);

    @Query("""
            SELECT r FROM TicketChatReadReceipt r
            JOIN FETCH r.user
            LEFT JOIN FETCH r.lastReadMessage
            WHERE r.ticket.id = :ticketId
            ORDER BY r.readAt DESC
            """)
    List<TicketChatReadReceipt> findAllByTicketId(@Param("ticketId") Long ticketId);
}
