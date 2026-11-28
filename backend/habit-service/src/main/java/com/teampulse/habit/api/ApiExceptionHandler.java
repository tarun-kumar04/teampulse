package com.teampulse.habit.api;

import com.teampulse.habit.service.BadRequestException;
import com.teampulse.habit.service.HabitNotFoundException;
import com.teampulse.habit.service.IdempotencyConflictException;
import com.teampulse.habit.service.SharedHabitNotFoundException;
import com.teampulse.habit.security.IdentityUnavailableException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.validation.method.ParameterErrors;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.net.URI;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class ApiExceptionHandler {

    private static final Logger LOGGER = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(HabitNotFoundException.class)
    ResponseEntity<ProblemDetail> handleNotFound(HabitNotFoundException exception, HttpServletRequest request) {
        return problem(HttpStatus.NOT_FOUND, "Habit not found.", request.getRequestURI());
    }

    @ExceptionHandler(SharedHabitNotFoundException.class)
    ResponseEntity<ProblemDetail> handleSharedNotFound(SharedHabitNotFoundException exception,
                                                       HttpServletRequest request) {
        return problem(HttpStatus.NOT_FOUND, "Shared habit not found.", request.getRequestURI());
    }

    @ExceptionHandler(IdentityUnavailableException.class)
    ResponseEntity<ProblemDetail> handleIdentityUnavailable(IdentityUnavailableException exception,
                                                            HttpServletRequest request) {
        return problem(HttpStatus.SERVICE_UNAVAILABLE, "Authorization is temporarily unavailable.",
                request.getRequestURI());
    }

    @ExceptionHandler(IdempotencyConflictException.class)
    ResponseEntity<ProblemDetail> handleConflict(IdempotencyConflictException exception, HttpServletRequest request) {
        return problem(HttpStatus.CONFLICT, "Idempotency-Key was already used with a different request.",
                request.getRequestURI());
    }

    @ExceptionHandler(BadRequestException.class)
    ResponseEntity<ProblemDetail> handleBadRequest(BadRequestException exception, HttpServletRequest request) {
        return problem(HttpStatus.BAD_REQUEST, exception.getMessage(), request.getRequestURI());
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ResponseEntity<ProblemDetail> handleTypeMismatch(MethodArgumentTypeMismatchException exception,
                                                     HttpServletRequest request) {
        return problem(HttpStatus.BAD_REQUEST, "Path parameter has an invalid format.", request.getRequestURI());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ProblemDetail> handleValidation(MethodArgumentNotValidException exception,
                                                   HttpServletRequest request) {
        ProblemDetail problem = createProblem(HttpStatus.UNPROCESSABLE_ENTITY,
                "One or more request fields are invalid.", request.getRequestURI());
        List<Map<String, String>> errors = exception.getBindingResult().getFieldErrors().stream()
                .sorted(Comparator.comparing(FieldError::getField))
                .map(error -> Map.of("field", error.getField(), "message", safeValidationMessage(error)))
                .toList();
        problem.setProperty("errors", errors);
        return ResponseEntity.unprocessableEntity().body(problem);
    }

    @ExceptionHandler(HandlerMethodValidationException.class)
    ResponseEntity<ProblemDetail> handleMethodValidation(HandlerMethodValidationException exception,
                                                         HttpServletRequest request) {
        ProblemDetail problem = createProblem(HttpStatus.UNPROCESSABLE_ENTITY,
                "One or more request fields are invalid.", request.getRequestURI());
        List<Map<String, String>> errors = new java.util.ArrayList<>();
        exception.getAllValidationResults().forEach(result -> {
            if (result instanceof ParameterErrors parameterErrors) {
                parameterErrors.getFieldErrors().stream()
                        .sorted(Comparator.comparing(FieldError::getField))
                        .map(error -> Map.of("field", error.getField(), "message", safeValidationMessage(error)))
                        .forEach(errors::add);
            } else {
                String field = result.getMethodParameter().getParameterName();
                errors.add(Map.of("field", field == null ? "request" : field, "message", "is invalid"));
            }
        });
        problem.setProperty("errors", errors);
        return ResponseEntity.unprocessableEntity().body(problem);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ProblemDetail> handleUnreadable(HttpMessageNotReadableException exception,
                                                    HttpServletRequest request) {
        return problem(HttpStatus.BAD_REQUEST, "Request body is malformed or contains unsupported fields.",
                request.getRequestURI());
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    ResponseEntity<ProblemDetail> handleUnsupportedMedia(HttpMediaTypeNotSupportedException exception,
                                                          HttpServletRequest request) {
        return problem(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Content-Type must be application/json.",
                request.getRequestURI());
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ProblemDetail> handleUnexpected(Exception exception, HttpServletRequest request) {
        LOGGER.error("Unhandled API failure: {}", exception.getClass().getSimpleName());
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, "An unexpected error occurred.", request.getRequestURI());
    }

    private ResponseEntity<ProblemDetail> problem(HttpStatus status, String detail, String instance) {
        return ResponseEntity.status(status).body(createProblem(status, detail, instance));
    }

    private ProblemDetail createProblem(HttpStatus status, String detail, String instance) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setType(URI.create("about:blank"));
        problem.setTitle(status.getReasonPhrase());
        problem.setInstance(URI.create(instance));
        return problem;
    }

    private String safeValidationMessage(FieldError error) {
        return switch (error.getCode() == null ? "" : error.getCode()) {
            case "NotBlank" -> "must not be blank";
            case "Size" -> "has an invalid length";
            default -> "is invalid";
        };
    }
}
