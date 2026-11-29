package com.example.flashsale.messaging;

/** The broker did not confirm an event within the send timeout, or rejected it. */
public class EventPublishException extends RuntimeException {

    public EventPublishException(String message, Throwable cause) {
        super(message, cause);
    }
}
