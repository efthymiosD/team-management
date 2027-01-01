package com.decoupledx.teammanagement.shared;

import java.net.URI;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/// REST error surface extension (FEAT-003 D9/D12): conflicts with a
/// structured duplicates payload render the payload ON the 409 ProblemDetail.
/// Plain business errors keep falling through to the library's
/// GlobalExceptionHandler — this advice only handles the payload variant.
@RestControllerAdvice(annotations = RestController.class)
@Order(Ordered.HIGHEST_PRECEDENCE)
public class ConflictPayloadAdvice {

    @ExceptionHandler(PayloadConflictException.class)
    ProblemDetail handlePayloadConflict(PayloadConflictException exception) {
        ProblemDetail problem = ProblemDetail.forStatus(exception.errorCode().httpStatus());
        problem.setType(URI.create("urn:decoupledx:error:"
                + exception.errorCode().name().toLowerCase()));
        problem.setTitle(exception.errorCode().name());
        problem.setDetail(exception.getMessage());
        exception.payload().forEach(problem::setProperty);
        return problem;
    }
}
