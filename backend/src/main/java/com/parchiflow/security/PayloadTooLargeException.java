package com.parchiflow.security;

import java.io.IOException;

/** Thrown from the request stream when a body exceeds the cap (surfaced as 413 by GlobalExceptionHandler). */
public class PayloadTooLargeException extends IOException {
    public PayloadTooLargeException() {
        super("Request body too large", null);
    }
}
