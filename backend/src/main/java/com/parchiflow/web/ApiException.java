package com.parchiflow.web;

import org.springframework.http.HttpStatus;

/** Expected, client-facing failure. The message is safe to show to the caller. */
public class ApiException extends RuntimeException {
    private final HttpStatus status;

    public ApiException(HttpStatus status, String message) {
        super(message, null, false, false); // no stack trace capture: cheap, nothing to leak
        this.status = status;
    }

    public HttpStatus status() {
        return status;
    }
}
