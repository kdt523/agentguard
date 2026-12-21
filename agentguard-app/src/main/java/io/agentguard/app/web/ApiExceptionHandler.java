package io.agentguard.app.web;

import io.agentguard.app.service.InvalidScanRequestException;
import io.agentguard.app.service.ScanNotFoundException;
import io.agentguard.app.service.ScanNotReadyException;
import io.agentguard.app.service.UnknownServerException;
import jakarta.validation.ConstraintViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/** Maps service errors to RFC 9457 problem responses. */
@RestControllerAdvice
public class ApiExceptionHandler {

  @ExceptionHandler(UnknownServerException.class)
  ProblemDetail unknownServer(UnknownServerException e) {
    return problem(HttpStatus.NOT_FOUND, "Unknown server", e.getMessage());
  }

  @ExceptionHandler(io.agentguard.app.redteam.RedTeamRunNotFoundException.class)
  ProblemDetail runNotFound(io.agentguard.app.redteam.RedTeamRunNotFoundException e) {
    return problem(HttpStatus.NOT_FOUND, "Unknown red-team run", e.getMessage());
  }

  @ExceptionHandler(io.agentguard.app.adapter.llm.LlmOutputException.class)
  ProblemDetail llmOutput(io.agentguard.app.adapter.llm.LlmOutputException e) {
    return problem(HttpStatus.BAD_GATEWAY, "LLM answer unusable", e.getMessage());
  }

  @ExceptionHandler(ScanNotFoundException.class)
  ProblemDetail scanNotFound(ScanNotFoundException e) {
    return problem(HttpStatus.NOT_FOUND, "Unknown scan", e.getMessage());
  }

  @ExceptionHandler(ScanNotReadyException.class)
  ProblemDetail notReady(ScanNotReadyException e) {
    return problem(HttpStatus.CONFLICT, "Scan not completed", e.getMessage());
  }

  @ExceptionHandler(InvalidScanRequestException.class)
  ProblemDetail invalidScan(InvalidScanRequestException e) {
    return problem(HttpStatus.BAD_REQUEST, "Invalid scan request", e.getMessage());
  }

  @ExceptionHandler(MethodArgumentTypeMismatchException.class)
  ProblemDetail typeMismatch(MethodArgumentTypeMismatchException e) {
    return problem(
        HttpStatus.BAD_REQUEST, "Invalid request", "invalid value for '" + e.getName() + "'");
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
