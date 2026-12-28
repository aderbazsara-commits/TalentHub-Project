package com.talenthub.web;

import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/** Format homogène des erreurs REST (conserve la clé « error » pour compatibilité frontend). */
@RestControllerAdvice
public class ApiErrors {
    @ExceptionHandler(AccessDeniedException.class)
    ResponseEntity<Map<String, Object>> forbidden(HttpServletRequest req) {
        return build(403, "Votre rôle ne permet pas cette action", req);
    }

    @ExceptionHandler(DuplicateKeyException.class)
    ResponseEntity<Map<String, Object>> duplicate(HttpServletRequest req) {
        return build(409, "Ressource déjà existante", req);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<Map<String, Object>> invalid(MethodArgumentNotValidException e, HttpServletRequest req) {
        String msg = e.getBindingResult().getFieldErrors().stream()
            .findFirst().map(fe -> fe.getField() + ": " + fe.getDefaultMessage()).orElse("Données invalides");
        return build(400, msg, req);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<Map<String, Object>> badArg(IllegalArgumentException e, HttpServletRequest req) {
        return build(400, e.getMessage() == null ? "Requête invalide" : e.getMessage(), req);
    }

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<Map<String, Object>> handle(ResponseStatusException e, HttpServletRequest req) {
        return build(e.getStatusCode().value(), String.valueOf(e.getReason()), req);
    }

    private ResponseEntity<Map<String, Object>> build(int status, String message, HttpServletRequest req) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("timestamp", Instant.now().toString());
        body.put("status", status);
        body.put("error", message);
        body.put("path", req == null ? "" : req.getRequestURI());
        return ResponseEntity.status(status).body(body);
    }
}
