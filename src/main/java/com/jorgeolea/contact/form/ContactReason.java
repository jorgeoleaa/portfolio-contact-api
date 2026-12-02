package com.jorgeolea.contact.form;

import java.util.Arrays;
import java.util.Optional;

/** Same values as `reasons` in the website. */
public enum ContactReason {
    JOB("job", "Oferta de trabajo"),
    PROJECT("project", "Proyecto"),
    OTHER("other", "Otro");

    private final String value;
    private final String label;

    ContactReason(String value, String label) {
        this.value = value;
        this.label = label;
    }

    public String label() {
        return label;
    }

    public static Optional<ContactReason> of(String value) {
        return Arrays.stream(values()).filter(reason -> reason.value.equals(value)).findFirst();
    }
}
