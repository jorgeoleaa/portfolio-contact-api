package com.jorgeolea.contact.error;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/** Turns every failure into a ProblemDetail with the `code` the website understands. */
@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler
    ProblemDetail invalid(InvalidContactException exception) {
        ProblemDetail problem = problem(HttpStatus.BAD_REQUEST, "validation");
        problem.setProperty("fields", exception.fields());
        return problem;
    }

    @ExceptionHandler
    ProblemDetail verification(VerificationException exception) {
        log.info("Verification rejected: {}", exception.getMessage());
        return problem(HttpStatus.FORBIDDEN, "verification");
    }

    @ExceptionHandler
    ProblemDetail unavailable(UnavailableException exception) {
        log.error("Message not sent: {}", exception.getMessage());
        return problem(HttpStatus.SERVICE_UNAVAILABLE, "unavailable");
    }

    /** Logs only where it failed: the message of an unknown exception could hold personal data. */
    @ExceptionHandler
    ProblemDetail unexpected(Exception exception) {
        StackTraceElement[] trace = exception.getStackTrace();
        log.error(
                "Unexpected {} at {}",
                exception.getClass().getName(),
                trace.length > 0 ? trace[0] : "unknown");
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, "unavailable");
    }

    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(
            HttpMessageNotReadableException exception,
            HttpHeaders headers,
            HttpStatusCode status,
            WebRequest request) {
        return ResponseEntity.badRequest().body(problem(HttpStatus.BAD_REQUEST, "validation"));
    }

    private static ProblemDetail problem(HttpStatus status, String code) {
        ProblemDetail problem = ProblemDetail.forStatus(status);
        problem.setProperty("code", code);
        return problem;
    }
}
