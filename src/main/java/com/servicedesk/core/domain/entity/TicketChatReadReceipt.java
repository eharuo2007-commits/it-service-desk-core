package com.servicedesk.core.domain.entity;

import jakarta.persistence.*;

import java.time.LocalDateTime;

@Entity
@Table(
        name = "ticket_chat_read_receipts",
        uniqueConstraints = @UniqueConstraint(name = "uk_chat_read_ticket_user", columnNames = {"ticket_id", "user_id"})
)
public class TicketChatReadReceipt {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "ticket_id", nullable = false)
    private Ticket ticket;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "last_read_message_id")
    private TicketComment lastReadMessage;

    @Column(name = "read_at", nullable = false)
    private LocalDateTime readAt;

    public TicketChatReadReceipt() {
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Ticket getTicket() {
        return ticket;
    }

    public void setTicket(Ticket ticket) {
        this.ticket = ticket;
    }

    public User getUser() {
        return user;
    }

    public void setUser(User user) {
        this.user = user;
    }

    public TicketComment getLastReadMessage() {
        return lastReadMessage;
    }

    public void setLastReadMessage(TicketComment lastReadMessage) {
        this.lastReadMessage = lastReadMessage;
    }

    public LocalDateTime getReadAt() {
        return readAt;
    }

    public void setReadAt(LocalDateTime readAt) {
        this.readAt = readAt;
    }
}
