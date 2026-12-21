package com.lan.assignment.submission.controller;

import com.lan.assignment.submission.dto.CreateRevisionRequestDto;
import com.lan.assignment.submission.dto.RevisionRequestDto;
import com.lan.assignment.submission.dto.SubmissionDto;
import com.lan.assignment.submission.service.SubmissionService;
import com.lan.assignment.submission.service.SubmissionTxService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;

@RestController
@RequestMapping("/api/v1")
public class SubmissionController {

    private final SubmissionService submissionService;

    public SubmissionController(SubmissionService submissionService) {
        this.submissionService = submissionService;
    }

    @PostMapping(
            value = "/assignments/{assignmentId}/submissions",
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE
    )
    public ResponseEntity<SubmissionDto> submitAssignment(
            @PathVariable("assignmentId") Long assignmentId,
            @RequestParam(value = "clientRequestId", required = false) String clientRequestId,
            @RequestPart(value = "files", required = false) List<MultipartFile> files,
            HttpServletRequest request
    ) {
        SubmissionTxService.TxCommitResult result =
                submissionService.submit(assignmentId, clientRequestId, files, request);
        HttpStatus status = result.idempotentReplay() ? HttpStatus.OK : HttpStatus.CREATED;
        return ResponseEntity.status(status).body(result.submission());
    }

    @GetMapping("/assignments/{assignmentId}/submissions")
    public ResponseEntity<List<?>> listAssignmentSubmissions(
            @PathVariable("assignmentId") Long assignmentId,
            HttpServletRequest request
    ) {
        return ResponseEntity.ok(submissionService.listSubmissionsForAssignment(assignmentId, request));
    }

    @GetMapping("/my-submissions")
    public ResponseEntity<List<SubmissionDto>> listMySubmissions(HttpServletRequest request) {
        return ResponseEntity.ok(submissionService.listMySubmissions(request));
    }

    @PostMapping("/assignments/{assignmentId}/students/{studentId}/revision-requests")
    public ResponseEntity<RevisionRequestDto> createRevisionRequest(
            @PathVariable("assignmentId") Long assignmentId,
            @PathVariable("studentId") Long studentId,
            @Valid @RequestBody CreateRevisionRequestDto createDto,
            HttpServletRequest request
    ) {
        RevisionRequestDto created =
                submissionService.createRevisionRequest(assignmentId, studentId, createDto, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @GetMapping("/submission-files/{fileId}/download")
    public void downloadSubmissionFile(
            @PathVariable("fileId") Long fileId,
            HttpServletRequest request,
            HttpServletResponse response
    ) throws IOException {
        submissionService.downloadSubmissionFile(fileId, request, response);
    }
}
