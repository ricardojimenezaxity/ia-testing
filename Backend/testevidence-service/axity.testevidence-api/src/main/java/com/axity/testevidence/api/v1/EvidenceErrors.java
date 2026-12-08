package com.axity.testevidence.api.v1;

import com.axity.testevidence.commons.evidence.EvidenceFailure;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.HttpMediaTypeNotSupportedException;

@Profile({"req004","req005integration","req006authenticated"})
@RestControllerAdvice(basePackageClasses=EvidenceController.class)
public class EvidenceErrors {
  private static final Logger LOG=LoggerFactory.getLogger(EvidenceErrors.class);
  @ExceptionHandler(Exception.class)
  public ResponseEntity<ProblemDetail> handle(Exception ex,HttpServletRequest request) {
    int status=500;
    if(ex instanceof EvidenceFailure failure) status=failure.status();
    else if(ex instanceof MaxUploadSizeExceededException) status=413;
    else if(ex instanceof HttpMediaTypeNotSupportedException) status=415;
    else if(ex instanceof ServletRequestBindingException || ex instanceof MethodArgumentTypeMismatchException
        || ex instanceof MissingServletRequestPartException) status=400;
    String correlation=UUID.randomUUID().toString();
    if(status==500) LOG.error("event=EVIDENCE_FAILURE correlation={} type={}",correlation,ex.getClass().getSimpleName());
    String detail=switch(status) {
      case 400 -> "Invalid request parameters.";
      case 404 -> "Evidence not found.";
      case 409 -> "Evidence conflict or content unavailable.";
      case 413 -> "Evidence exceeds 5242880 bytes.";
      case 415 -> "Only image/png is supported.";
      case 422 -> "Invalid or unsupported PNG content.";
      default -> "Evidence custody operation failed.";
    };
    ProblemDetail problem=ProblemDetail.forStatusAndDetail(HttpStatusCode.valueOf(status),detail);
    problem.setType(URI.create("about:blank"));
    // Never reflect an untrusted raw URI, query, filename or exception message.
    problem.setInstance(URI.create("urn:uuid:"+correlation));
    return ResponseEntity.status(status).header("X-Correlation-ID",correlation)
        .contentType(MediaType.APPLICATION_PROBLEM_JSON).body(problem);
  }
}
