package com.lan.assignment.subject.service;

import com.lan.assignment.subject.dto.SubjectDto;
import com.lan.assignment.subject.repository.SubjectRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class SubjectService {

    private final SubjectRepository subjectRepository;

    public SubjectService(SubjectRepository subjectRepository) {
        this.subjectRepository = subjectRepository;
    }

    @Transactional(readOnly = true)
    public List<SubjectDto> listAllSubjects() {
        return subjectRepository.findAllByOrderBySubjectNameAsc()
                .stream()
                .map(SubjectDto::from)
                .toList();
    }
}
