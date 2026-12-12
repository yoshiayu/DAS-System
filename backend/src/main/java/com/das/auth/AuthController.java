package com.das.auth;

import java.util.Map;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/auth")
class AuthController {
    @GetMapping("/csrf")
    Map<String, String> csrf(CsrfToken token) {
        return Map.of("header", token.getHeaderName(), "token", token.getToken());
    }

    @GetMapping("/me")
    Map<String, Object> me(Authentication authentication) {
        String login=authentication.getPrincipal() instanceof SecurityConfig.AccountPrincipal account
            ? account.loginName : authentication.getName();
        return Map.of("username",login,"roles",authentication.getAuthorities().stream()
            .map(org.springframework.security.core.GrantedAuthority::getAuthority)
            .filter(role->role.startsWith("ROLE_")).map(role->role.substring(5)).toList());
    }
}
