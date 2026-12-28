package com.koracan.bea.rpc;

/** Error thrown by an RPC method implementation, mapped to a JSON-RPC error object. */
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
