package com.commitcraft.core.llm;

/** 模型调用异常 */
public class LlmException extends RuntimeException {

    private final int status;

    public LlmException(String message) {
        this(message, 0, null);
    }

    public LlmException(String message, Throwable cause) {
        this(message, 0, cause);
    }

    public LlmException(String message, int status, Throwable cause) {
        super(message, cause);
        this.status = status;
    }

    public int status() {
        return status;
    }
}