package com.das.auth;

import java.nio.charset.StandardCharsets;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.context.SecurityContextHolderFilter;

@Configuration
@EnableMethodSecurity
public class SecurityConfig {
    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(12);
    }

    @Bean
    UserDetailsService users(JdbcClient db) {
        return login -> db.sql("""
            select username,login_name,password_hash,authority,auth_version from accounts where login_name=? and retired_at is null
            """).param(login)
            .query((rs, n) -> new AccountPrincipal(rs.getString("username"),rs.getString("login_name"),
                rs.getString("password_hash"),rs.getString("authority"),rs.getLong("auth_version")))
            .optional().orElseThrow(() -> new UsernameNotFoundException("Invalid credentials"));
    }

    static final class AccountPrincipal extends User {
        final String loginName;
        final long version;

        AccountPrincipal(String username,String loginName,String password,String authority,long version) {
            super(username,password,java.util.List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_"+authority)));
            this.loginName=loginName;
            this.version=version;
        }
    }

    @Bean
    ApplicationRunner bootstrap(JdbcClient db, PasswordEncoder encoder,
            @Value("${das.admin-user}") String username, @Value("${das.admin-password}") String password) {
        return args -> {
            if (password.isBlank()) return;
            validatePassword(password);
            if (db.sql("select count(*) from accounts where username = ?").param(username)
                    .query(Integer.class).single() == 0) {
                db.sql("insert into accounts(username,login_name,password_hash,authority) values (?,?,?,'ADMIN') on conflict do nothing")
                    .params(username,username,encoder.encode(password)).update();
            }
        };
    }

    public static void validatePassword(String password) {
        if (password.length() < 12 || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new IllegalArgumentException("パスワードは12文字以上、UTF-8で72バイト以下にしてください。");
        }
    }

    @Bean
    SecurityFilterChain api(HttpSecurity http,JdbcClient db) throws Exception {
        return http
            .addFilterAfter(new AccountSessionFilter(db), SecurityContextHolderFilter.class)
            .addFilterBefore(new AuthRateLimit(), UsernamePasswordAuthenticationFilter.class)
            .authorizeHttpRequests(auth -> auth
                .requestMatchers("/actuator/health", "/api/v1/auth/csrf", "/api/v1/auth/login").permitAll()
                .requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").hasRole("ADMIN")
                .anyRequest().authenticated())
            .requestCache(cache -> cache.disable())
            .formLogin(form -> form.loginProcessingUrl("/api/v1/auth/login")
                .successHandler((req, res, auth) -> res.setStatus(204))
                .failureHandler((req, res, ex) -> res.sendError(401)))
            .logout(logout -> logout.logoutUrl("/api/v1/auth/logout")
                .logoutSuccessHandler((req, res, auth) -> res.setStatus(204)))
            .exceptionHandling(errors -> errors.authenticationEntryPoint((req, res, ex) -> res.sendError(401)))
            .build();
    }
}
