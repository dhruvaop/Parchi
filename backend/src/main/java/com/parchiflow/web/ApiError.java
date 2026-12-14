package com.parchiflow.web;

import java.time.Instant;

/** Uniform error body. Deliberately has NO exception/trace/class fields. */
public record ApiError(Instant timestamp, int status, String error, String message, String path) {}
