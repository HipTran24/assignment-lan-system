package com.lan.assignment.assignment.controller;

import com.lan.assignment.assignment.dto.AssignmentDetailDto;
import com.lan.assignment.assignment.dto.AssignmentFileDto;
import com.lan.assignment.assignment.dto.AssignmentSummaryDto;
import com.lan.assignment.assignment.dto.CreateAssignmentRequest;
import com.lan.assignment.assignment.dto.LockAssignmentRequest;
import com.lan.assignment.assignment.dto.UpdateAssignmentRequest;
import com.lan.assignment.assignment.service.AssignmentService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

@RestController
@RequestMapping("/api/v1")
public class AssignmentController {

    private final AssignmentService assignmentService;

    public AssignmentController(AssignmentService assignmentService) {
        this.assignmentService = assignmentService;
    }

    @GetMapping("/classes/{classId}/assignments")
    public List<AssignmentSummaryDto> listClassAssignments(
            @PathVariable Long classId,
            HttpServletRequest request
    ) {
        return assignmentService.listClassAssignments(classId, request);
    }

    @PostMapping("/classes/{classId}/assignments")
    public ResponseEntity<AssignmentDetailDto> createAssignment(
            @PathVariable Long classId,
            @Valid @RequestBody CreateAssignmentRequest body,
            HttpServletRequest request
    ) {
        AssignmentDetailDto created = assignmentService.createAssignment(classId, body, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @GetMapping("/assignments/{assignmentId}")
    public AssignmentDetailDto getAssignmentDetail(
            @PathVariable Long assignmentId,
            HttpServletRequest request
    ) {
        return assignmentService.getAssignmentDetail(assignmentId, request);
    }

    @PutMapping("/assignments/{assignmentId}")
    public AssignmentDetailDto updateAssignment(
            @PathVariable Long assignmentId,
            @Valid @RequestBody UpdateAssignmentRequest body,
            HttpServletRequest request
    ) {
        return assignmentService.updateAssignment(assignmentId, body, request);
    }

    @PostMapping("/assignments/{assignmentId}/publish")
    public AssignmentDetailDto publishAssignment(
            @PathVariable Long assignmentId,
            HttpServletRequest request
    ) {
        return assignmentService.publishAssignment(assignmentId, request);
    }

    @PatchMapping("/assignments/{assignmentId}/lock")
    public AssignmentDetailDto lockAssignment(
            @PathVariable Long assignmentId,
            @Valid @RequestBody LockAssignmentRequest body,
            HttpServletRequest request
    ) {
        return assignmentService.lockAssignment(assignmentId, body, request);
    }

    @PatchMapping("/assignments/{assignmentId}/archive")
    public AssignmentDetailDto archiveAssignment(
            @PathVariable Long assignmentId,
            HttpServletRequest request
    ) {
        return assignmentService.archiveAssignment(assignmentId, request);
    }

    @PostMapping(value = "/assignments/{assignmentId}/files", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<List<AssignmentFileDto>> uploadAssignmentFiles(
            @PathVariable Long assignmentId,
            @RequestParam("files") List<MultipartFile> files,
            HttpServletRequest request
    ) {
        List<AssignmentFileDto> uploaded = assignmentService.uploadAssignmentFiles(assignmentId, files, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(uploaded);
    }

    @DeleteMapping("/assignments/{assignmentId}/files/{fileId}")
    public ResponseEntity<Void> deleteAssignmentFile(
            @PathVariable Long assignmentId,
            @PathVariable Long fileId,
            HttpServletRequest request
    ) {
        assignmentService.deleteAssignmentFile(assignmentId, fileId, request);
        return ResponseEntity.noContent().build();
    }

    @RequestMapping(
            path = "/assignment-files/{fileId}/download",
            method = {RequestMethod.GET, RequestMethod.HEAD}
    )
    public void downloadAssignmentFile(
            @PathVariable Long fileId,
            HttpServletRequest request,
            HttpServletResponse response
    ) {
        assignmentService.downloadAssignmentFile(fileId, request, response);
    }
}
