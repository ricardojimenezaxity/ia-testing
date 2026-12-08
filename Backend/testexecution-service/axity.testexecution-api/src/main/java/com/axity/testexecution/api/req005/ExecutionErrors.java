package com.axity.testexecution.api.req005;
import com.axity.testexecution.commons.execution.ExecutionTypes.Failure;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.context.annotation.Profile;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.bind.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.http.converter.HttpMessageNotReadableException;
import java.net.URI;
import java.util.UUID;

@RestControllerAdvice @Profile({"req005internal","req006authenticated"})
public class ExecutionErrors {
  @ExceptionHandler(Exception.class) public ResponseEntity<ProblemDetail> handle(Exception ex,HttpServletRequest request) {
    int status=500; String code="INTERNAL_ERROR";
    if(ex instanceof Failure f) { status=f.status(); code=f.getMessage(); }
    else if(ex instanceof MethodArgumentNotValidException || ex instanceof MethodArgumentTypeMismatchException
        || ex instanceof MissingRequestHeaderException || ex instanceof HttpMessageNotReadableException) { status=400; code="INVALID_REQUEST"; }
    else if(ex instanceof org.springframework.dao.OptimisticLockingFailureException) { status=409; code="EXECUTION_CONFLICT"; }
    var id=UUID.randomUUID().toString(); var problem=ProblemDetail.forStatusAndDetail(HttpStatusCode.valueOf(status),code);
    problem.setInstance(URI.create("urn:uuid:"+id)); problem.setProperty("correlationId",id);
    return ResponseEntity.status(status).header("X-Correlation-ID",id).body(problem);
  }
}
