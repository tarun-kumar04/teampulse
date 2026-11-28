package com.teampulse.identity.api;

import com.teampulse.identity.service.IdentityBadRequestException;
import com.teampulse.identity.service.IdentityConflictException;
import com.teampulse.identity.service.IdentityNotFoundException;
import com.teampulse.identity.service.InvalidCredentialsException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.net.URI;

@RestControllerAdvice
public class IdentityExceptionHandler {
    @ExceptionHandler(IdentityNotFoundException.class)
    ResponseEntity<ProblemDetail> notFound(RuntimeException exception, HttpServletRequest request) {
        return problem(HttpStatus.NOT_FOUND, "Identity resource not found.", request);
    }

    @ExceptionHandler({IdentityConflictException.class, org.springframework.dao.DataIntegrityViolationException.class})
    ResponseEntity<ProblemDetail> conflict(RuntimeException exception, HttpServletRequest request) {
        return problem(HttpStatus.CONFLICT, "Identity state conflicts with the request.", request);
    }

    @ExceptionHandler({IdentityBadRequestException.class, MethodArgumentNotValidException.class,
            MethodArgumentTypeMismatchException.class,
            org.springframework.http.converter.HttpMessageNotReadableException.class})
    ResponseEntity<ProblemDetail> badRequest(Exception exception, HttpServletRequest request) {
        return problem(HttpStatus.BAD_REQUEST, "Request is invalid.", request);
    }

    @ExceptionHandler(InvalidCredentialsException.class)
    ResponseEntity<ProblemDetail> unauthorized(InvalidCredentialsException exception, HttpServletRequest request) {
        return problem(HttpStatus.UNAUTHORIZED, "Invalid username or password.", request);
    }

    private ResponseEntity<ProblemDetail> problem(HttpStatus status, String detail, HttpServletRequest request) {
        ProblemDetail result = ProblemDetail.forStatusAndDetail(status, detail);
        result.setType(URI.create("about:blank"));
        result.setTitle(status.getReasonPhrase());
        result.setInstance(URI.create(request.getRequestURI()));
        return ResponseEntity.status(status).body(result);
    }
}
