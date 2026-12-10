package com.das.school;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

interface StudentRepository extends JpaRepository<Student, Long> {
    List<Student> findAllByClassIdOrderByStudentNumber(long classId);
}
