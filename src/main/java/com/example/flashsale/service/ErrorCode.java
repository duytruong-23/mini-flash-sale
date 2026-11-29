package com.example.flashsale.service;

import org.springframework.http.HttpStatus;

/** Business errors of the order flow, with the HTTP status they map to. */
public enum ErrorCode {

    SALE_NOT_FOUND(HttpStatus.NOT_FOUND, "Sale not found"),
    SOLD_OUT(HttpStatus.CONFLICT, "Sold out"),
    ALREADY_PURCHASED(HttpStatus.CONFLICT, "Already purchased"),
    RATE_LIMITED(HttpStatus.TOO_MANY_REQUESTS, "Too many requests"),
    ORDER_NOT_PUBLISHED(HttpStatus.SERVICE_UNAVAILABLE, "Order could not be placed");

    private final HttpStatus status;
    private final String title;

    ErrorCode(HttpStatus status, String title) {
        this.status = status;
        this.title = title;
    }

    public HttpStatus status() {
        return status;
    }

    public String title() {
        return title;
    }
}
