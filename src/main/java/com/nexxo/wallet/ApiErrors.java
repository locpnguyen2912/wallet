// nexxo-fp: 8b9bd6d4
package com.nexxo.wallet;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.converter.HttpMessageNotReadableException;

@RestControllerAdvice
class ApiErrors {
    record Problem(String message) {}

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<Problem> rejected(ResponseStatusException error) {
        return ResponseEntity.status(error.getStatusCode()).body(new Problem(error.getReason()));
    }

    @ExceptionHandler({org.springframework.web.bind.ServletRequestBindingException.class,
            org.springframework.beans.TypeMismatchException.class, HttpMessageNotReadableException.class,
            org.springframework.web.bind.MethodArgumentNotValidException.class})
    ResponseEntity<Problem> invalid() {
        return ResponseEntity.badRequest().body(new Problem("Check the request fields and headers"));
    }
}
