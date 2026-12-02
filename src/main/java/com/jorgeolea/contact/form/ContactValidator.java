package com.jorgeolea.contact.form;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Same rules and error codes as `validateContact` in the website. Both projects test them with a
 * copy of contact-cases.json. Both languages count length in UTF-16 units.
 */
final class ContactValidator {

    static final int NAME_MAX = 100;
    static final int EMAIL_MAX = 254;
    static final int MESSAGE_MIN = 20;
    static final int MESSAGE_MAX = 2000;

    /**
     * Stricter than the website: the address ends up in Reply-To, so it also rejects control
     * characters and the symbols that mean something in an address header.
     */
    private static final String PART = "[^\\s@\\p{Cntrl}<>()\\[\\],;:\"\\\\]+";

    private static final Pattern EMAIL =
            Pattern.compile(PART + "@" + PART + "\\." + PART, Pattern.UNICODE_CHARACTER_CLASS);

    private ContactValidator() {}

    /** Error code of each invalid field, or an empty map. */
    static Map<String, String> validate(ContactRequest request) {
        Map<String, String> errors = new LinkedHashMap<>();

        if (request.name().isEmpty()) errors.put("name", "required");
        else if (request.name().length() > NAME_MAX) errors.put("name", "tooLong");

        // Length goes first, so the pattern never runs on a huge text.
        if (request.email().isEmpty()) errors.put("email", "required");
        else if (request.email().length() > EMAIL_MAX) errors.put("email", "tooLong");
        else if (!EMAIL.matcher(request.email()).matches()) errors.put("email", "email");

        if (ContactReason.of(request.reason()).isEmpty()) errors.put("reason", "required");

        if (request.message().isEmpty()) errors.put("message", "required");
        else if (request.message().length() < MESSAGE_MIN) errors.put("message", "tooShort");
        else if (request.message().length() > MESSAGE_MAX) errors.put("message", "tooLong");

        return errors;
    }
}
