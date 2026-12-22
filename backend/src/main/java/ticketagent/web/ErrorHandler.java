package ticketagent.web;

import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import ticketagent.application.RequestException;

/** Errors in the shape the frontend reads: {"detail": "…"}. */
@RestControllerAdvice
class ErrorHandler {

    @ExceptionHandler
    ResponseEntity<Map<String, String>> handle(RequestException error) {
        HttpStatus status = switch (error.reason()) {
            case INVALID -> HttpStatus.UNPROCESSABLE_CONTENT;
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case CONFLICT -> HttpStatus.CONFLICT;
            case UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
        };
        return ResponseEntity.status(status).body(Map.of("detail", error.getMessage()));
    }
}
