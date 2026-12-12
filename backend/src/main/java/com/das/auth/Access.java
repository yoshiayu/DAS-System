package com.das.auth;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

@Component
public class Access {
    private final JdbcClient db;

    Access(JdbcClient db) {
        this.db = db;
    }

    public String username() {
        return SecurityContextHolder.getContext().getAuthentication().getName();
    }

    public boolean admin() {
        return SecurityContextHolder.getContext().getAuthentication().getAuthorities().stream()
            .anyMatch(role -> role.getAuthority().equals("ROLE_ADMIN"));
    }

    public boolean canWrite() {
        return SecurityContextHolder.getContext().getAuthentication().getAuthorities().stream()
            .anyMatch(role -> java.util.Set.of("ROLE_ADMIN","ROLE_INSTRUCTOR").contains(role.getAuthority()));
    }

    public void requireClass(long classId) {
        if (!db.sql("select exists(select 1 from classes where id=? and archived_at is null)").param(classId).query(Boolean.class).single()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND,"有効なクラスが見つかりません。");
        }
        if (!admin() && !db.sql("select exists(select 1 from account_classes where username=? and class_id=?)")
                .params(username(), classId).query(Boolean.class).single()) {
            throw new AccessDeniedException("クラスへのアクセス権限がありません。");
        }
    }

    public long requireTeam(long teamId) {
        long classId = db.sql("select class_id from teams where id=?").param(teamId).query(Long.class)
            .optional().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "チームが見つかりません。"));
        requireClass(classId);
        return classId;
    }

    public void audit(Long classId, String action, String subject) {
        audit(classId, action, subject, "{}");
    }

    public void audit(Long classId, String action, String subject, String json) {
        db.sql("insert into audit_logs(username,class_id,action,subject,detail) values (?,?,?,?,?::jsonb)")
            .params(username(), classId, action, subject, json).update();
    }
}
