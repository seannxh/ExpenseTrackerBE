package com.springboot.api.expensetracker.bank;

/** A failed Plaid call. {@code code} is Plaid's error_code, or UNAVAILABLE when there was no usable answer. */
public class PlaidException extends RuntimeException {

    private final String code;

    public PlaidException(String code) {
        super("Plaid call failed: " + code);
        this.code = code;
    }

    public String getCode() {
        return code;
    }
}
