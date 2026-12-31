package com.koracan.tea.model;

public class TeaException extends RuntimeException {

    public final int code;

    public TeaException(int code, String message) {
        super(message);
        this.code = code;
    }

    public TeaException(int code, String message, Throwable cause) {
        super(message, cause);
        this.code = code;
    }
}
