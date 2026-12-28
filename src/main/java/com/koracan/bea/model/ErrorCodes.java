package com.koracan.bea.model;

/** Application level JSON-RPC error codes. */
public final class ErrorCodes {

    public static final int UNKNOWN_HANDLE = -32000;
    public static final int NOT_LOADED = -32001;
    public static final int UNSUPPORTED = -32002;
    public static final int BAD_STATE = -32003;
    public static final int NOT_FOUND = -32004;
    public static final int AMBIGUOUS = -32005;
    public static final int CRAFT_FAILED = -32006;
    public static final int INTERNAL = -32099;

    private ErrorCodes() {}
}
