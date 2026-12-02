package com.jorgeolea.contact.form;

/**
 * Body of POST /api/contact. Missing values become empty strings, so nothing else handles nulls.
 *
 * @param website honeypot: people never see it
 */
public record ContactRequest(
        String name,
        String email,
        String reason,
        String message,
        String website,
        String turnstileToken) {

    public ContactRequest {
        name = clean(name);
        email = clean(email);
        reason = clean(reason);
        message = clean(message);
        website = clean(website);
        turnstileToken = clean(turnstileToken);
    }

    private static String clean(String value) {
        return value == null ? "" : value.strip();
    }

    /** Hides the personal data from logs and error messages. */
    @Override
    public String toString() {
        return "ContactRequest[hidden]";
    }
}
