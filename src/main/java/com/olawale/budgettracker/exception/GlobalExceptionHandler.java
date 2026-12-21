package com.olawale.budgettracker.exception;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import lombok.extern.slf4j.Slf4j;

@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

        // Bad request body → 400 with per-field messages
        @ExceptionHandler(MethodArgumentNotValidException.class)
        public ResponseEntity<ApiError> handleValidation(MethodArgumentNotValidException ex) {
                Map<String, String> fields = new LinkedHashMap<>();
                ex.getBindingResult().getFieldErrors()
                                .forEach(e -> fields.put(e.getField(), e.getDefaultMessage()));

                var body = new ApiError(HttpStatus.BAD_REQUEST.value(),
                                "Validation failed", fields, Instant.now());
                return ResponseEntity.badRequest().body(body);
        }

        // Malformed JSON / invalid number format / missing body → 400.
        // Without this, Jackson parse failures would surface as a raw 500.
        @ExceptionHandler(HttpMessageNotReadableException.class)
        public ResponseEntity<ApiError> handleUnreadable(HttpMessageNotReadableException ex) {
                var body = new ApiError(HttpStatus.BAD_REQUEST.value(),
                                "Malformed request body", Map.of(), Instant.now());
                return ResponseEntity.badRequest().body(body);
        }

        // Email taken → 409
        @ExceptionHandler(EmailAlreadyExistsException.class)
        public ResponseEntity<ApiError> handleConflict(EmailAlreadyExistsException ex) {
                var body = new ApiError(HttpStatus.CONFLICT.value(),
                                ex.getMessage(), Map.of(), Instant.now());
                return ResponseEntity.status(HttpStatus.CONFLICT).body(body);
        }

        @ExceptionHandler (InvalidCredentialsException.class)
        public ResponseEntity<ApiError> handleBadCredentials(InvalidCredentialsException ex) {
                var body = new ApiError(HttpStatus.UNAUTHORIZED.value(), ex.getMessage(), Map.of(), Instant.now());
                return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(body);
        }

        @ExceptionHandler(InvalidTokenException.class)
        public ResponseEntity<ApiError> handleInvalidToken(InvalidTokenException ex) {
                var body = new ApiError(HttpStatus.UNAUTHORIZED.value(), ex.getMessage(), Map.of(), Instant.now());
                return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(body);
        }

        // Authenticated identity no longer resolves → 401, so the client re-authenticates.
        @ExceptionHandler(AuthenticatedUserNotFoundException.class)
        public ResponseEntity<ApiError> handleUnresolvableUser(AuthenticatedUserNotFoundException ex) {
                var body = new ApiError(HttpStatus.UNAUTHORIZED.value(), ex.getMessage(), Map.of(), Instant.now());
                return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(body);
        }

        // Safety net for constraint breaches (FK/CHECK). Valid requests can never
        // reach it; anything that does is treated as a bad request, not a server fault.
        // Message is fixed and generic — no SQL, no table or constraint names.
        @ExceptionHandler(DataIntegrityViolationException.class)
        public ResponseEntity<ApiError> handleIntegrity(DataIntegrityViolationException ex) {
                log.warn("Data integrity violation handled: {}", ex.getMessage());
                var body = new ApiError(HttpStatus.BAD_REQUEST.value(),
                                "Request violates data integrity", Map.of(), Instant.now());
                return ResponseEntity.badRequest().body(body);
        }

        // Resource not found or not owned → 404. No information leakage about
        // other users' resources.
        @ExceptionHandler(ResourceNotFoundException.class)
        public ResponseEntity<ApiError> handleNotFound(ResourceNotFoundException ex) {
            var body = new ApiError(HttpStatus.NOT_FOUND.value(),
                            ex.getMessage(), Map.of(), Instant.now());
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(body);
        }

        // Category already exists for this user and type → 409
        @ExceptionHandler(CategoryAlreadyExistsException.class)
        public ResponseEntity<ApiError> handleCategoryAlreadyExists(CategoryAlreadyExistsException ex) {
            var body = new ApiError(HttpStatus.CONFLICT.value(),
                            ex.getMessage(), Map.of(), Instant.now());
            return ResponseEntity.status(HttpStatus.CONFLICT).body(body);
        }

        // Invalid category type → 400
        @ExceptionHandler(InvalidCategoryTypeException.class)
        public ResponseEntity<ApiError> handleInvalidCategoryType(InvalidCategoryTypeException ex) {
            var body = new ApiError(HttpStatus.BAD_REQUEST.value(),
                            ex.getMessage(), Map.of(), Instant.now());
            return ResponseEntity.badRequest().body(body);
        }

        // Last resort: log the full cause server-side, expose only a generic message.
        @ExceptionHandler(Exception.class)
        public ResponseEntity<ApiError> handleUnexpected(Exception ex) {
                log.error("Unhandled exception", ex);
                var body = new ApiError(HttpStatus.INTERNAL_SERVER_ERROR.value(),
                                "An unexpected error occurred", Map.of(), Instant.now());
                return ResponseEntity.internalServerError().body(body);
        }

        public record ApiError(int status, String message,
                        Map<String, String> fieldErrors, Instant timestamp) {
        }
}
