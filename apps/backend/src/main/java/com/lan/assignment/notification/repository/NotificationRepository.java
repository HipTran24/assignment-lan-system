package com.lan.assignment.notification.repository;

import com.lan.assignment.notification.entity.Notification;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface NotificationRepository extends JpaRepository<Notification, Long> {

    List<Notification> findByClassIdOrderByCreatedAtDesc(Long classId);

    List<Notification> findByAssignmentIdOrderByCreatedAtDesc(Long assignmentId);
}
