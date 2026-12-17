package io.answercache.web;

/** A request body went over {@code app.max-request-size}. Answered with 413. */
public class RequestTooLargeException extends RuntimeException {
    public RequestTooLargeException(long maxBytes) {
        super("Request body is larger than " + maxBytes + " bytes");
    }
}
