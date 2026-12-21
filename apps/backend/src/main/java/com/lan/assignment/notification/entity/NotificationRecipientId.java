package com.lan.assignment.notification.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

import java.io.Serializable;
import java.util.Objects;

@Embeddable
public class NotificationRecipientId implements Serializable {

    @Column(name = "NotificationId", nullable = false)
    private Long notificationId;

    @Column(name = "UserId", nullable = false)
    private Long userId;

    protected NotificationRecipientId() {
    }

    public NotificationRecipientId(Long notificationId, Long userId) {
        this.notificationId = notificationId;
        this.userId = userId;
    }

    public Long getNotificationId() {
        return notificationId;
    }

    public void setNotificationId(Long notificationId) {
        this.notificationId = notificationId;
    }

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof NotificationRecipientId that)) return false;
        return Objects.equals(notificationId, that.notificationId) && Objects.equals(userId, that.userId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(notificationId, userId);
    }
}
