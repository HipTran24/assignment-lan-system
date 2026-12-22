package com.lan.assignment.classroom.controller;

import com.lan.assignment.classroom.dto.ClassMemberResponse;
import com.lan.assignment.classroom.service.ClassMemberQueryService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
public class ClassMemberQueryController {
    private final ClassMemberQueryService service;

    public ClassMemberQueryController(ClassMemberQueryService service) {
        this.service = service;
    }

    public List<ClassMemberResponse> members(Long classId) {
        return service.list(classId, null);
    }

    @GetMapping("/api/v1/classes/{classId}/members")
    public List<ClassMemberResponse> members(@PathVariable("classId") Long classId, HttpServletRequest request) {
        return service.list(classId, request);
    }
}
