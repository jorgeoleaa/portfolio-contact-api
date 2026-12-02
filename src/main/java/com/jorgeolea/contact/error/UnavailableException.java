package com.jorgeolea.contact.error;

import org.springframework.core.NestedRuntimeException;

/** The message cannot be sent now and it is not the visitor's fault. The text reaches the log. */
public class UnavailableException extends RuntimeException {

    public UnavailableException(String message) {
        super(message);
    }

    /** Keeps only the type of the cause: its message could hold personal data. */
    public UnavailableException(String message, NestedRuntimeException cause) {
        super(message + ": " + cause.getMostSpecificCause().getClass().getSimpleName());
    }
}
