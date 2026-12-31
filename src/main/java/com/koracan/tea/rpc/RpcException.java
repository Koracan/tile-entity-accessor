package com.koracan.tea.rpc;

public class RpcException extends RuntimeException {

    public final int code;
    public final Object data;

    public RpcException(int code, String message) {
        super(message);
        this.code = code;
        this.data = null;
    }

    public RpcException(int code, String message, Object data) {
        super(message);
        this.code = code;
        this.data = data;
    }
}
