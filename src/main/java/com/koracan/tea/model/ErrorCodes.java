package com.koracan.tea.model;

import com.koracan.tea.rpc.RpcException;

public final class ErrorCodes {

    public static final int PARSE_ERROR = -32700;
    public static final int INVALID_REQUEST = -32600;
    public static final int METHOD_NOT_FOUND = -32601;
    public static final int INVALID_PARAMS = -32602;
    public static final int INTERNAL_ERROR = -32603;
    public static final int UNKNOWN_HANDLE = -32000;
    public static final int NOT_LOADED = -32001;
    public static final int UNSUPPORTED = -32002;
    public static final int BAD_STATE = -32003;
    public static final int NOT_FOUND = -32004;
    public static final int AMBIGUOUS = -32005;
    public static final int CRAFT_FAILED = -32006;
    public static final int INTERNAL = -32099;

    private ErrorCodes() {}

    public static RpcException invalidParams(String message) {
        return new RpcException(INVALID_PARAMS, message);
    }

    public static RpcException invalidParams(String message, Object data) {
        return new RpcException(INVALID_PARAMS, message, data);
    }

    public static RpcException rpcError(int code, String message) {
        return new RpcException(code, message);
    }

    public static RpcException rpcError(int code, String message, Object data) {
        return new RpcException(code, message, data);
    }

    public static TeaException teaError(int code, String message) {
        return new TeaException(code, message);
    }

    public static TeaException teaError(int code, String message, Throwable cause) {
        return new TeaException(code, message, cause);
    }
}
