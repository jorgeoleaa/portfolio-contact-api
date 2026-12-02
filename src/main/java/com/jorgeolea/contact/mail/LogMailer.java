package com.jorgeolea.contact.mail;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** Local development: shows the email instead of sending it. */
@Component
@Profile("dev")
class LogMailer implements ContactMailer {

    private static final Logger log = LoggerFactory.getLogger(LogMailer.class);

    @Override
    public void send(ContactMail mail) {
        log.info("Email not sent (dev)\n{}\n{}", mail.subject(), mail.text());
    }
}
