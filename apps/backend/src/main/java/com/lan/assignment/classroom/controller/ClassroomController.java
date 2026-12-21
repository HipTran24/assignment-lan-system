package com.lan.assignment.classroom.controller;

import com.lan.assignment.classroom.dto.ClassSummaryDto;
import com.lan.assignment.classroom.dto.CreateClassRequest;
import com.lan.assignment.classroom.dto.JoinClassRequest;
import com.lan.assignment.classroom.service.ClassroomService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * REST Controller quan ly lop hoc va thanh vien (Bao B2-3):
 * - GET /api/v1/classes
 * - POST /api/v1/classes
 * - PATCH /api/v1/classes/{classId}/archive
 * - POST /api/v1/classes/join
 * - DELETE /api/v1/classes/{classId}/members/{studentId}
 * (Giu rieng GET /api/v1/classes/{classId}/members cho Tien T2-4 de khong xung dot.)
 */
@RestController
@RequestMapping("/api/v1/classes")
public class ClassroomController {

    private final ClassroomService classroomService;

    public ClassroomController(ClassroomService classroomService) {
        this.classroomService = classroomService;
    }

    @GetMapping
    public List<ClassSummaryDto> listClasses() {
        return classroomService.listClasses();
    }

    @PostMapping
    public ResponseEntity<ClassSummaryDto> createClass(
            @Valid @RequestBody CreateClassRequest body,
            HttpServletRequest request
    ) {
        ClassSummaryDto created = classroomService.createClass(body, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @PatchMapping("/{classId}/archive")
    public ClassSummaryDto archiveClass(
            @PathVariable Long classId,
            HttpServletRequest request
    ) {
        return classroomService.archiveClass(classId, request);
    }

    @PostMapping("/join")
    public ClassSummaryDto joinClass(
            @Valid @RequestBody JoinClassRequest body,
            HttpServletRequest request
    ) {
        return classroomService.joinClass(body, request);
    }

    @DeleteMapping("/{classId}/members/{studentId}")
    public ResponseEntity<Void> removeMember(
            @PathVariable Long classId,
            @PathVariable Long studentId,
            HttpServletRequest request
    ) {
        classroomService.removeMember(classId, studentId, request);
        return ResponseEntity.noContent().build();
    }
}
