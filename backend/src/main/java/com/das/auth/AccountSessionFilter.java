package com.das.auth;

import java.io.IOException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.web.filter.OncePerRequestFilter;

final class AccountSessionFilter extends OncePerRequestFilter {
    private final JdbcClient db;
    private final SecurityContextLogoutHandler logout=new SecurityContextLogoutHandler();

    AccountSessionFilter(JdbcClient db) { this.db=db; }

    @Override
    protected void doFilterInternal(HttpServletRequest request,HttpServletResponse response,FilterChain chain)
            throws IOException,ServletException {
        var authentication=SecurityContextHolder.getContext().getAuthentication();
        if (authentication!=null && authentication.getPrincipal() instanceof SecurityConfig.AccountPrincipal account
                && !db.sql("select exists(select 1 from accounts where username=? and retired_at is null and auth_version=?)")
                    .params(account.getUsername(),account.version).query(Boolean.class).single()) {
            logout.logout(request,response,authentication);
        }
        chain.doFilter(request,response);
    }
}
