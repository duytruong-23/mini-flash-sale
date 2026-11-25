package com.example.flashsale.service;

/** A business rule rejected the request; {@link #code()} says which one. */
public class FlashSaleException extends RuntimeException {

    private final ErrorCode code;

    public FlashSaleException(ErrorCode code, String detail) {
        super(detail);
        this.code = code;
    }

    public ErrorCode code() {
        return code;
    }
}
