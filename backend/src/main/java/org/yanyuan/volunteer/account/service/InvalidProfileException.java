package org.yanyuan.volunteer.account.service;

public class InvalidProfileException extends RuntimeException {
    private final String code;
    private final String field;

    InvalidProfileException(String code, String field, String message) {
        super(message);
        this.code = code;
        this.field = field;
    }

    public String code() { return code; }
    public String field() { return field; }
}
