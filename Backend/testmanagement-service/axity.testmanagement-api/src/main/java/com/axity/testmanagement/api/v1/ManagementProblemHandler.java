package com.axity.testmanagement.api.v1;

import java.net.URI;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.*;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import com.axity.testmanagement.commons.management.ManagementFailure;
import com.axity.testmanagement.commons.management.ManagementFailure.InputError;

@RestControllerAdvice(basePackageClasses = ManagementController.class)
@Order(Ordered.HIGHEST_PRECEDENCE)
public class ManagementProblemHandler {
  private static final Logger LOG = LoggerFactory.getLogger(ManagementProblemHandler.class);
  @ExceptionHandler(Exception.class)
  public ResponseEntity<ProblemDetail> handle(Exception exception, HttpServletRequest request) {
    int status;
    String detail;
    String correlationId = null;
    List<InputError> errors = List.of();
    if (exception instanceof ManagementFailure failure) {
      status = failure.status(); detail = failure.getMessage(); errors = failure.errors();
    } else if (exception instanceof MaxUploadSizeExceededException) {
      status = 413; detail = "Workbook exceeds the upload limit.";
    } else if (exception instanceof DataIntegrityViolationException || exception instanceof OptimisticLockingFailureException) {
      status = 409; detail = "Resource conflict: duplicate code, concurrent change or dependent resources. No changes committed.";
    } else if (exception instanceof org.springframework.beans.TypeMismatchException
        || exception instanceof org.springframework.http.converter.HttpMessageNotReadableException) {
      status = 400; detail = "Invalid request syntax or parameters.";
    } else if (exception instanceof ErrorResponse response) {
      status = response.getStatusCode().value(); detail = "Invalid HTTP request.";
    } else {
      status = 500; detail = "Internal error; request could not be completed.";
      // Server-generated correlation only: never log request paths, client IDs,
      // exception messages/causes or a Throwable (which could contain SQL/data).
      correlationId = UUID.randomUUID().toString();
      LOG.error("Management request failed; exceptionType={} correlationId={}",
          exception.getClass().getName(), correlationId);
    }
    if (status == 400 && errors.isEmpty()) errors = List.of(new InputError(null, null, null, "REQUEST", "Invalid request syntax or parameters."));
    var problem = ProblemDetail.forStatusAndDetail(HttpStatusCode.valueOf(status), detail);
    problem.setInstance(URI.create(request.getRequestURI()));
    if (!errors.isEmpty()) problem.setProperty("errors", errors);
    var response = ResponseEntity.status(status).contentType(MediaType.APPLICATION_PROBLEM_JSON);
    if (correlationId != null) response.header("X-Correlation-ID", correlationId);
    return response.body(problem);
  }
}
