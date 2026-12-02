package com.jorgeolea.contact.mail;

public interface ContactMailer {

    /** Throws UnavailableException if the message was not accepted for delivery. */
    void send(ContactMail mail);
}
