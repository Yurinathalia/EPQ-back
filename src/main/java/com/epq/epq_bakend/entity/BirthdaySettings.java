package com.epq.epq_bakend.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "birthday_settings")
public class BirthdaySettings {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "send_mode", nullable = false, length = 20)
    private String sendMode = "MANUAL"; // MANUAL | AUTO

    @Column(name = "selection_mode", nullable = false, length = 20)
    private String selectionMode = "MANUAL"; // MANUAL | RANDOM

    @Column(name = "default_template_id")
    private Long defaultTemplateId;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getSendMode() { return sendMode; }
    public void setSendMode(String sendMode) { this.sendMode = sendMode; }
    public String getSelectionMode() { return selectionMode; }
    public void setSelectionMode(String selectionMode) { this.selectionMode = selectionMode; }
    public Long getDefaultTemplateId() { return defaultTemplateId; }
    public void setDefaultTemplateId(Long defaultTemplateId) { this.defaultTemplateId = defaultTemplateId; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
