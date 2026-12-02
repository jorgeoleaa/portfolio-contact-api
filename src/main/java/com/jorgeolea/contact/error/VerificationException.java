package com.jorgeolea.contact.error;

/** Turnstile does not vouch for this visitor. */
public class VerificationException extends RuntimeException {

    public VerificationException(String message) {
        super(message);
    }
}
