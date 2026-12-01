package com.expensetracker.exception;

/** Thrown when tenant data is touched without a validated tenant context (fail closed, never default). */
public class TenantContextMissingException extends RuntimeException {

    public TenantContextMissingException(String message) {
        super(message);
    }
}
