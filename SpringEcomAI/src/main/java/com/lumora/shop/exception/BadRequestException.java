package com.lumora.shop.exception;

/** Maps to HTTP 400 Bad Request in GlobalExceptionHandler. */
public class BadRequestException extends RuntimeException {
    public BadRequestException(String message) {
        super(message);
    }
}
