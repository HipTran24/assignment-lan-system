package com.lan.assignment;

import com.lan.assignment.assignment.entity.Assignment;
import com.lan.assignment.assignment.entity.AssignmentStatus;
import com.lan.assignment.assignment.repository.AssignmentRepository;
import com.lan.assignment.classroom.entity.Classroom;
import com.lan.assignment.classroom.entity.MemberStatus;
import com.lan.assignment.classroom.repository.ClassMemberRepository;
import com.lan.assignment.classroom.repository.ClassroomRepository;
import com.lan.assignment.subject.entity.Subject;
import com.lan.assignment.subject.repository.SubjectRepository;
import com.lan.assignment.user.entity.UserRole;
import com.lan.assignment.user.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Integration test kiem chung Giai doan 1 (An - A1-5) tren MySQL 8.0 that:
 *  1. Hibernate ddl-auto=validate khop 100% 14 bang V1__init.sql + du lieu seed V2__seed_demo.sql
 *  2. Collation utf8mb4_0900_as_ci phan biet dau tieng Viet ("Toán" != "Toan")
 *  3. Tai khoan app_user bi MySQL tu choi UPDATE/DELETE tren bang AuditLogs
 */
@SpringBootTest(properties = "app.discovery.enabled=false")
class DatabaseSchemaIntegrationTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private SubjectRepository subjectRepository;

    @Autowired
    private ClassroomRepository classroomRepository;

    @Autowired
    private ClassMemberRepository classMemberRepository;

    @Autowired
    private AssignmentRepository assignmentRepository;

    @Test
    void schemaAndSeedDataShouldMatchExpectations() {
        assertThat(userRepository.countByRoleAndIsActiveTrue(UserRole.ADMIN)).isGreaterThanOrEqualTo(1);
        assertThat(userRepository.countByRoleAndIsActiveTrue(UserRole.TEACHER)).isGreaterThanOrEqualTo(1);
        assertThat(userRepository.countByRoleAndIsActiveTrue(UserRole.STUDENT)).isGreaterThanOrEqualTo(40);

        assertThat(userRepository.findByUsername("admin")).isPresent();
        assertThat(userRepository.findByUsername("gv.nguyen")).isPresent();
        assertThat(userRepository.findByUsername("sv220001")).isPresent();

        Classroom classroom = classroomRepository.findByJoinCode("NET2026A").orElseThrow();
        assertThat(classMemberRepository.countByIdClassIdAndStatus(classroom.getClassId(), MemberStatus.ACTIVE))
                .isEqualTo(40);

        List<Assignment> assignments = assignmentRepository.findByClassIdOrderByDueAtDesc(classroom.getClassId());
        assertThat(assignments).hasSizeGreaterThanOrEqualTo(2);
        assertThat(assignments).anyMatch(a -> a.getStatus() == AssignmentStatus.PUBLISHED);
    }

    @Test
    void vietnameseDiacriticsShouldBeDistinctInSubjects() {
        Integer equalCheck = jdbcTemplate.queryForObject(
                "SELECT ('Toán' = 'Toan' COLLATE utf8mb4_0900_as_ci)",
                Integer.class
        );
        assertThat(equalCheck).isZero();

        Subject toanCoDau = subjectRepository.findBySubjectName("Toán").orElseThrow();
        Subject toanKhongDau = subjectRepository.findBySubjectName("Toan").orElseThrow();
        assertThat(toanCoDau.getSubjectId()).isNotEqualTo(toanKhongDau.getSubjectId());
    }

    @Test
    void appUserShouldBeDeniedDeleteAndUpdateOnAuditLogs() {
        // app_user duoc phep SELECT tren AuditLogs
        Integer count = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM AuditLogs", Integer.class);
        assertThat(count).isNotNull();

        // app_user bi tu choi DELETE tren AuditLogs (MySQL error 1142)
        assertThatThrownBy(() -> jdbcTemplate.execute("DELETE FROM AuditLogs WHERE LogId = -1"))
                .isInstanceOf(DataAccessException.class)
                .hasStackTraceContaining("DELETE command denied");

        // app_user bi tu choi UPDATE tren AuditLogs (MySQL error 1142)
        assertThatThrownBy(() -> jdbcTemplate.execute("UPDATE AuditLogs SET Action = 'TEST' WHERE LogId = -1"))
                .isInstanceOf(DataAccessException.class)
                .hasStackTraceContaining("UPDATE command denied");
    }
}
