package io.agentguard.app.web;

import io.agentguard.app.service.UnknownServerException;
import jakarta.validation.ConstraintViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;

/** Maps service errors to RFC 9457 problem responses. */
@RestControllerAdvice
public class ApiExceptionHandler {

  @ExceptionHandler(UnknownServerException.class)
  ProblemDetail unknownServer(UnknownServerException e) {
    return problem(HttpStatus.NOT_FOUND, "Unknown server", e.getMessage());
  }

  @ExceptionHandler({ConstraintViolationException.class, HandlerMethodValidationException.class})
  ProblemDetail invalid(Exception e) {
    return problem(HttpStatus.BAD_REQUEST, "Invalid request", "request parameters are invalid");
  }

  private static ProblemDetail problem(HttpStatus status, String title, String detail) {
    ProblemDetail p = ProblemDetail.forStatusAndDetail(status, detail);
    p.setTitle(title);
    return p;
  }
}
