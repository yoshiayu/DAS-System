package com.das.auth;

import java.io.IOException;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;

final class AuthRateLimit extends OncePerRequestFilter {
    private static final int MAX_BUCKETS = 4096;
    private final Map<String,Integer> counts = new HashMap<>();
    private long window;

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !"POST".equals(request.getMethod()) || !"/api/v1/auth/login".equals(request.getServletPath());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,HttpServletResponse response,FilterChain chain)
            throws ServletException, IOException {
        if (!allow(request.getRemoteAddr(),Instant.now().getEpochSecond())) {
            response.setHeader("Retry-After","60");
            response.sendError(429);
            return;
        }
        chain.doFilter(request,response);
    }

    synchronized boolean allow(String address,long epochSecond) {
        long current = Math.floorDiv(epochSecond,60);
        if (current != window) {
            window = current;
            counts.clear();
        }
        if (!counts.containsKey(address) && counts.size()>=MAX_BUCKETS) return false;
        int count = counts.getOrDefault(address,0);
        if (count>=12) return false;
        counts.put(address,count+1);
        return true;
    }
}
