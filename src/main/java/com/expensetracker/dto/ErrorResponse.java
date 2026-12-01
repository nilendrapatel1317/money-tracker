package com.expensetracker.dto;

import java.time.Instant;
import java.util.Map;
import org.springframework.http.HttpStatus;

public record ErrorResponse(boolean success, int status, String error, String message,
                            Map<String, String> fieldErrors, Instant timestamp, String path) {

    public static ErrorResponse of(HttpStatus status, String code, String message,
                                   Map<String, String> fieldErrors, String path) {
        return new ErrorResponse(false, status.value(), code, message, fieldErrors, Instant.now(), path);
    }
}
