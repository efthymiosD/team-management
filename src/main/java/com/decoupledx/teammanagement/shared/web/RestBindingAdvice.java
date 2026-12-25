package com.decoupledx.teammanagement.shared.web;

import java.net.URI;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * REST-only companion of the library's GlobalExceptionHandler: a request
 * body that fails JSON binding (malformed or type-invalid) surfaces as the
 * same VALIDATION_FAILED problem shape instead of a generic 400.
 */
@RestControllerAdvice(annotations = RestController.class)
class RestBindingAdvice {

    private final String urnBase;

    RestBindingAdvice(
            @Value("${app.common.problem-urn-base:urn:decoupledx:error}") String urnBase) {
        this.urnBase = urnBase;
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ProblemDetail handleUnreadable(HttpMessageNotReadableException exception) {
        ProblemDetail problem = ProblemDetail.forStatus(422);
        problem.setType(URI.create(urnBase + ":validation_failed"));
        problem.setTitle("VALIDATION_FAILED");
        problem.setDetail("The request body is invalid");
        return problem;
    }
}
