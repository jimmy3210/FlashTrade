package com.tradex.flashtrade.mock.controller;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.tradex.flashtrade.mock.service.MockOrderValidationException;
import com.tradex.flashtrade.mock.service.MockOrderStateException;
import com.tradex.flashtrade.mock.service.MockResourceNotFoundException;

@RestControllerAdvice
public class MockRequestExceptionHandler {

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Map<String, Object>> handleBeanValidation(MethodArgumentNotValidException exception) {
        Map<String, String> fieldErrors = new LinkedHashMap<>();
        exception.getBindingResult().getFieldErrors().forEach(error ->
                fieldErrors.putIfAbsent(error.getField(), error.getDefaultMessage()));
        return badRequest(fieldErrors);
    }

    @ExceptionHandler(MockOrderValidationException.class)
    public ResponseEntity<Map<String, Object>> handleOrderValidation(MockOrderValidationException exception) {
        return badRequest(exception.getFieldErrors());
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Map<String, Object>> handleMalformedRequest() {
        return badRequest(Map.of("requestBody", "must be valid JSON matching the mock request shape"));
    }

    @ExceptionHandler(MockResourceNotFoundException.class)
    public ResponseEntity<Map<String, Object>> handleMissingResource() {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(Map.of("code", "MOCK_RESOURCE_NOT_FOUND", "message", "The mock resource was not found."));
    }

    @ExceptionHandler(MockOrderStateException.class)
    public ResponseEntity<Map<String, Object>> handleInvalidOrderState() {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(Map.of("code", "MOCK_ORDER_STATE_CONFLICT", "message", "The mock order state does not allow this operation."));
    }

    private ResponseEntity<Map<String, Object>> badRequest(Map<String, String> fieldErrors) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(Map.of(
                        "code", "MOCK_VALIDATION_ERROR",
                        "message", "The mock request is invalid.",
                        "data", Map.of("fieldErrors", fieldErrors)
                ));
    }
}
