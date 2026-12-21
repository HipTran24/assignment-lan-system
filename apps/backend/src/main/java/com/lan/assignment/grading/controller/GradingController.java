package com.lan.assignment.grading.controller;

import com.lan.assignment.grading.dto.GradeResponseDto;
import com.lan.assignment.grading.dto.UpsertGradeRequest;
import com.lan.assignment.grading.service.AssignmentExportService;
import com.lan.assignment.grading.service.GradingService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;

@RestController
@RequestMapping("/api/v1")
public class GradingController {

    private final GradingService gradingService;
    private final AssignmentExportService assignmentExportService;

    public GradingController(
            GradingService gradingService,
            AssignmentExportService assignmentExportService
    ) {
        this.gradingService = gradingService;
        this.assignmentExportService = assignmentExportService;
    }

    @PutMapping("/submissions/{submissionId}/grade")
    public GradeResponseDto upsertDraftGrade(
            @PathVariable("submissionId") Long submissionId,
            @Valid @RequestBody UpsertGradeRequest request,
            HttpServletRequest httpRequest
    ) {
        return gradingService.upsertDraftGrade(submissionId, request, httpRequest);
    }

    @PostMapping("/submissions/{submissionId}/grade/publish")
    public GradeResponseDto publishGrade(
            @PathVariable("submissionId") Long submissionId,
            HttpServletRequest httpRequest
    ) {
        return gradingService.publishGrade(submissionId, httpRequest);
    }

    @GetMapping("/assignments/{assignmentId}/export")
    public void exportAssignment(
            @PathVariable("assignmentId") Long assignmentId,
            @RequestParam(name = "type", required = false) String type,
            HttpServletRequest request,
            HttpServletResponse response
    ) throws IOException {
        assignmentExportService.exportAssignment(assignmentId, type, request, response);
    }
}
