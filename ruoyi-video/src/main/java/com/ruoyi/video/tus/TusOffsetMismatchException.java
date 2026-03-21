package com.ruoyi.video.tus;

import java.io.IOException;

/**
 * Tus 上传偏移量不匹配异常
 *
 * 当客户端提供的 Upload-Offset 与服务器当前偏移量不一致时抛出
 * 协议要求返回 409 Conflict 状态码
 */
public class TusOffsetMismatchException extends IOException {

    private final long expectedOffset;
    private final long providedOffset;

    public TusOffsetMismatchException(long expectedOffset, long providedOffset) {
        super(String.format("Offset mismatch: expected %d, got %d", expectedOffset, providedOffset));
        this.expectedOffset = expectedOffset;
        this.providedOffset = providedOffset;
    }

    public long getExpectedOffset() {
        return expectedOffset;
    }

    public long getProvidedOffset() {
        return providedOffset;
    }
}