package com.springboot.api.expensetracker.exception;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;

import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Instant;
import java.util.Collections;
import java.util.Map;

/** Standard error body: {timestamp,status,error,message,fieldErrors}. */
public record ApiError(String timestamp, int status, String error, String message, Map<String, String> fieldErrors) {

    public static ApiError of(HttpStatus status, String message) {
        return of(status, message, Collections.emptyMap());
    }

    public static ApiError of(HttpStatus status, String message, Map<String, String> fieldErrors) {
        return new ApiError(Instant.now().toString(), status.value(), status.getReasonPhrase(), message, fieldErrors);
    }

    /** Writes the error from filters and entry points, where the controller advice does not apply. */
    public static void write(HttpServletResponse response, ObjectMapper mapper, HttpStatus status, String message)
            throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        mapper.writeValue(response.getWriter(), of(status, message));
    }
}
