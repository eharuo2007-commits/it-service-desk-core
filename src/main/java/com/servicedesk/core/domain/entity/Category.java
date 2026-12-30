package com.servicedesk.core.domain.entity;

import jakarta.persistence.*;

import java.time.LocalDateTime;
import java.util.Objects;

@Entity
@Table(name = "categories")
public class Category {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 100)
    private String name;

    @Column(length = 300)
    private String description;

    @Column(name = "queue_code", nullable = false, unique = true, length = 40)
    private String queueCode;

    @Column(name = "sla_first_response_hours", nullable = false)
    private Integer slaFirstResponseHours;

    @Column(name = "sla_resolution_hours", nullable = false)
    private Integer slaResolutionHours;

    @Column(nullable = false)
    private boolean active = true;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    public Category() {
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public String getQueueCode() {
        return queueCode;
    }

    public void setQueueCode(String queueCode) {
        this.queueCode = queueCode;
    }

    public Integer getSlaFirstResponseHours() {
        return slaFirstResponseHours;
    }

    public void setSlaFirstResponseHours(Integer slaFirstResponseHours) {
        this.slaFirstResponseHours = slaFirstResponseHours;
    }

    public Integer getSlaResolutionHours() {
        return slaResolutionHours;
    }

    public void setSlaResolutionHours(Integer slaResolutionHours) {
        this.slaResolutionHours = slaResolutionHours;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof Category category)) return false;
        return id != null && Objects.equals(id, category.id);
    }

    @Override
    public int hashCode() {
        return getClass().hashCode();
    }
}
