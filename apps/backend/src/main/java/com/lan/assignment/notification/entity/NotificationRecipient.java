package com.lan.assignment.notification.entity;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "NotificationRecipients")
public class NotificationRecipient {

    @EmbeddedId
    private NotificationRecipientId id;

    @Column(name = "ReadAt")
    private Instant readAt;

    protected NotificationRecipient() {
    }

    public NotificationRecipient(Long notificationId, Long userId) {
        this.id = new NotificationRecipientId(notificationId, userId);
    }

    public NotificationRecipientId getId() {
        return id;
    }

    public void setId(NotificationRecipientId id) {
        this.id = id;
    }

    public Instant getReadAt() {
        return readAt;
    }

    public void setReadAt(Instant readAt) {
        this.readAt = readAt;
    }
}
