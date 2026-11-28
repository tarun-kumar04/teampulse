package com.teampulse.eventtracking.api;

import com.teampulse.eventtracking.service.ActivityExceptions.Conflict;
import com.teampulse.eventtracking.service.ActivityExceptions.Forbidden;
import com.teampulse.eventtracking.service.ActivityExceptions.HabitReferenceUnavailable;
import com.teampulse.eventtracking.service.ActivityExceptions.InvalidRequest;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestControllerAdvice
public class ActivityExceptionHandler {
    private static final Logger log = LoggerFactory.getLogger(ActivityExceptionHandler.class);
    @ExceptionHandler(InvalidRequest.class)
    ResponseEntity<ProblemDetail> invalid(InvalidRequest ex, HttpServletRequest request) {
        return problem(HttpStatus.UNPROCESSABLE_ENTITY, ex.getMessage(), request, false);
    }
    @ExceptionHandler(Conflict.class)
    ResponseEntity<ProblemDetail> conflict(Conflict ex, HttpServletRequest request) {
        return problem(HttpStatus.CONFLICT, ex.getMessage(), request, false);
    }
    @ExceptionHandler(HabitReferenceUnavailable.class)
    ResponseEntity<ProblemDetail> habit(HabitReferenceUnavailable ex, HttpServletRequest request) {
        return problem(HttpStatus.CONFLICT, "Habit reference is unavailable; retry after projection synchronization.", request, true);
    }
    @ExceptionHandler(Forbidden.class)
    ResponseEntity<ProblemDetail> forbidden(Forbidden ex, HttpServletRequest request) {
        return problem(HttpStatus.FORBIDDEN, "You are not authorized to perform this action.", request, false);
    }
    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class})
    ResponseEntity<ProblemDetail> malformed(Exception ex, HttpServletRequest request) {
        return problem(HttpStatus.BAD_REQUEST, "Request is malformed or contains unsupported fields.", request, false);
    }
    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    ResponseEntity<ProblemDetail> media(Exception ex, HttpServletRequest request) {
        return problem(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Content-Type must be application/json.", request, false);
    }

    @ExceptionHandler(DataAccessException.class)
    ResponseEntity<ProblemDetail> unexpected(DataAccessException ex, HttpServletRequest request) {
        log.atError().addKeyValue("errorType", ex.getClass().getName()).log("Activity request failed");
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, "An unexpected error occurred.", request, false);
    }

    private ResponseEntity<ProblemDetail> problem(HttpStatus status, String message, HttpServletRequest request, boolean retry) {
        ProblemDetail detail = ProblemDetail.forStatusAndDetail(status, message);
        detail.setType(URI.create("about:blank"));
        detail.setInstance(URI.create(request.getRequestURI()));
        var response = ResponseEntity.status(status).cacheControl(CacheControl.noStore().cachePrivate());
        if (retry) response.header("Retry-After", "5");
        return response.body(detail);
    }
}