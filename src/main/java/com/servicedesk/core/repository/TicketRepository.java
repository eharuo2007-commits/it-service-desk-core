package com.servicedesk.core.repository;

import com.servicedesk.core.domain.entity.Ticket;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface TicketRepository extends JpaRepository<Ticket, Long> {

    @Query("""
            SELECT t FROM Ticket t
            JOIN FETCH t.requester
            LEFT JOIN FETCH t.technician
            JOIN FETCH t.category
            LEFT JOIN FETCH t.asset
            WHERE t.id = :id
            """)
    Optional<Ticket> findByIdWithDetails(@Param("id") Long id);

    @Query("""
            SELECT t FROM Ticket t
            JOIN FETCH t.requester
            LEFT JOIN FETCH t.technician
            JOIN FETCH t.category
            LEFT JOIN FETCH t.asset
            WHERE UPPER(t.code) = UPPER(:code)
            """)
    Optional<Ticket> findByCodeWithDetails(@Param("code") String code);

    @Query("""
            SELECT t FROM Ticket t
            JOIN FETCH t.requester
            LEFT JOIN FETCH t.technician
            JOIN FETCH t.category
            LEFT JOIN FETCH t.asset
            ORDER BY t.openedAt DESC
            """)
    List<Ticket> findAllWithDetails();

    @Query("""
            SELECT t FROM Ticket t
            JOIN FETCH t.requester
            LEFT JOIN FETCH t.technician
            JOIN FETCH t.category
            LEFT JOIN FETCH t.asset
            WHERE t.requester.id = :requesterId
            ORDER BY t.openedAt DESC
            """)
    List<Ticket> findByRequesterIdWithDetails(@Param("requesterId") Long requesterId);

    @Query("""
            SELECT t FROM Ticket t
            JOIN FETCH t.requester
            LEFT JOIN FETCH t.technician
            JOIN FETCH t.category
            LEFT JOIN FETCH t.asset
            WHERE t.technician.id = :technicianId
               OR t.category.id IN :queueIds
            ORDER BY t.openedAt DESC
            """)
    List<Ticket> findForTechnicianQueues(@Param("technicianId") Long technicianId,
                                        @Param("queueIds") Collection<Long> queueIds);

    @Query("""
            SELECT t FROM Ticket t
            JOIN FETCH t.requester
            LEFT JOIN FETCH t.technician
            JOIN FETCH t.category
            LEFT JOIN FETCH t.asset
            WHERE t.technician.id = :technicianId
            ORDER BY t.openedAt DESC
            """)
    List<Ticket> findByTechnicianIdWithDetails(@Param("technicianId") Long technicianId);

    @Query("SELECT t.status, COUNT(t) FROM Ticket t GROUP BY t.status")
    List<Object[]> countGroupedByStatus();

    @Query("""
            SELECT t.priority, COUNT(t) FROM Ticket t
            WHERE t.status IN (
                com.servicedesk.core.domain.enums.TicketStatus.ABERTO,
                com.servicedesk.core.domain.enums.TicketStatus.EM_ATENDIMENTO,
                com.servicedesk.core.domain.enums.TicketStatus.AGUARDANDO_USUARIO
            )
            GROUP BY t.priority
            """)
    List<Object[]> countActiveGroupedByPriority();

    @Query("""
            SELECT c.name, c.queueCode, COUNT(t)
            FROM Ticket t JOIN t.category c
            GROUP BY c.id, c.name, c.queueCode
            ORDER BY COUNT(t) DESC
            """)
    List<Object[]> countGroupedByCategory();

    @Query("""
            SELECT tech.name, tech.email, COUNT(t),
                   SUM(CASE WHEN t.status IN (
                       com.servicedesk.core.domain.enums.TicketStatus.RESOLVIDO,
                       com.servicedesk.core.domain.enums.TicketStatus.FECHADO
                   ) THEN 1 ELSE 0 END)
            FROM Ticket t JOIN t.technician tech
            GROUP BY tech.id, tech.name, tech.email
            ORDER BY COUNT(t) DESC
            """)
    List<Object[]> countGroupedByTechnician();

    @Query("""
            SELECT t FROM Ticket t
            WHERE t.resolvedAt IS NOT NULL
              AND t.status IN (
                  com.servicedesk.core.domain.enums.TicketStatus.RESOLVIDO,
                  com.servicedesk.core.domain.enums.TicketStatus.FECHADO
              )
            """)
    List<Ticket> findAllResolvedOrClosed();

    @Query("""
            SELECT t FROM Ticket t
            JOIN FETCH t.requester
            LEFT JOIN FETCH t.technician
            JOIN FETCH t.category
            LEFT JOIN FETCH t.asset
            WHERE t.status IN (
                com.servicedesk.core.domain.enums.TicketStatus.ABERTO,
                com.servicedesk.core.domain.enums.TicketStatus.EM_ATENDIMENTO,
                com.servicedesk.core.domain.enums.TicketStatus.AGUARDANDO_USUARIO
            )
            ORDER BY t.resolutionDueAt ASC
            """)
    List<Ticket> findAllActiveForSlaAnalysis();
}
