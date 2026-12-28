package com.talenthub.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/** Limite par adresse et par minute : 300 requêtes, dont 30 envois anonymes. En mémoire. */
@Component
public class RateLimitFilter extends OncePerRequestFilter {
    private final Map<String, AtomicInteger> counters = new ConcurrentHashMap<>();
    private long minute;
    private final int limit;

    public RateLimitFilter(@org.springframework.beans.factory.annotation.Value("${app.rate-limit:300}") int limit) { this.limit = limit; }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain) throws ServletException, IOException {
        boolean anonymousPost = "POST".equals(request.getMethod()) && request.getHeader("Authorization") == null;
        if (count(request.getRemoteAddr()) > limit || (anonymousPost && count("post|" + request.getRemoteAddr()) > 30)) {
            response.setStatus(429);
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write("{\"error\":\"Trop de requêtes, réessayez dans une minute.\"}");
            return;
        }
        chain.doFilter(request, response);
    }

    private int count(String key) {
        synchronized (counters) {
            long now = System.currentTimeMillis() / 60_000;
            if (now != minute) {
                counters.clear();
                minute = now;
            }
        }
        return counters.computeIfAbsent(key, k -> new AtomicInteger()).incrementAndGet();
    }
}
