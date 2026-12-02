package com.jorgeolea.contact.error;

import java.util.Map;

/** The visitor must correct some fields. */
public class InvalidContactException extends RuntimeException {

    private final transient Map<String, String> fields;

    public InvalidContactException(Map<String, String> fields) {
        super("Invalid fields: " + fields.keySet());
        this.fields = fields;
    }

    public Map<String, String> fields() {
        return fields;
    }
}
