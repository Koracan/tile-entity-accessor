package com.koracan.bea.model;

/** Exception carrying a JSON-RPC application error code. */
public class BeaException extends RuntimeException {

    public final int code;

    public BeaException(int code, String message) {
        super(message);
        this.code = code;
    }

    public BeaException(int code, String message, Throwable cause) {
        super(message, cause);
        this.code = code;
    }
}
