package com.jorgeolea.contact.mail;

/** Plain text only, so nothing the visitor writes is interpreted as HTML. */
public record ContactMail(String subject, String text, String replyTo) {}
