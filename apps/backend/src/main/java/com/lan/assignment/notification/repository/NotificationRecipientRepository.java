package com.lan.assignment.notification.repository;

import com.lan.assignment.notification.entity.NotificationRecipient;
import com.lan.assignment.notification.entity.NotificationRecipientId;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface NotificationRecipientRepository
        extends JpaRepository<NotificationRecipient, NotificationRecipientId> {

    List<NotificationRecipient> findByIdUserIdOrderByIdNotificationIdDesc(Long userId);

    long countByIdUserIdAndReadAtIsNull(Long userId);
}
