package com.das.school;

import jakarta.persistence.*;

@Entity
@Table(name = "students")
class Student {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;

    @Column(name = "class_id", nullable = false)
    long classId;

    @Column(name = "student_number", nullable = false)
    String studentNumber;

    @Column(nullable = false)
    String name;

    @Column(name = "github_login")
    String githubLogin;

    @Column(name="year_level")
    Short yearLevel;

    @Column(name="github_user_id")
    Long githubUserId;

    @Column(name="commit_email")
    String commitEmail;

    String responsibility;
    String notes;

    @Column(nullable = false)
    boolean active = true;
}
