package com.reactor.rust.dubbo.runtime;

import java.nio.ByteBuffer;

public final class NativeResponse implements AutoCloseable {
    private long handle;
    private final int status;
    private final ByteBuffer body;

    NativeResponse(long handle, int status, ByteBuffer body) {
        this.handle = handle;
        this.status = status;
        // JNI transfers this private buffer descriptor; only borrowed read-only views escape.
        this.body = body;
    }

    public int status() {
        return status;
    }

    public ByteBuffer body() {
        ensureOpen();
        return body.asReadOnlyBuffer();
    }

    int bodyLength() {
        ensureOpen();
        return body.remaining();
    }

    /**
     * Opt-in borrowed projection of a scalar List response. The response remains owned by
     * this object; close it in a try-with-resources block, including after errors/retries.
     * Writes absolute bytes without changing output position/limit. A negative result is
     * the required capacity; discard that prefix and retry with a larger buffer (no RPC).
     * No concurrent write/close or mutation of either buffer is permitted. This low-level
     * API does not replace the one-pass streaming List contract or decode record schemas.
     *
     * @param output caller-owned writable direct buffer, bounded by its current limit
     * @param offset absolute output start, independent of the buffer's position
     * @param scalar expected nullable item type, checked against every wire item
     * @param maxItems positive result-list limit; attachments have separate native limits
     * @param maxOutputBytes positive hard JSON byte budget, including brackets and escapes
     * @return written bytes, or negative required capacity; discard output on failure
     */
    public int writeScalarJsonList(ByteBuffer output, int offset, NativeJsonScalar scalar,
                                   int maxItems, int maxOutputBytes) {
        ensureOpen();
        java.util.Objects.requireNonNull(output, "output");
        java.util.Objects.requireNonNull(scalar, "scalar");
        if (!output.isDirect() || output.isReadOnly() || offset < 0 || offset > output.limit()) {
            throw new IllegalArgumentException("Native JSON requires a writable direct buffer and valid offset");
        }
        if (maxItems <= 0 || maxOutputBytes <= 0) {
            throw new IllegalArgumentException("Native JSON item and output limits must be positive");
        }
        return NativeDubboBridge.writeScalarJsonList(handle, output, offset, scalar.wireId,
                maxItems, maxOutputBytes);
    }

    int writeJsonList(ByteBuffer output, int offset, NativeJsonSchema schema, int maxItems, int maxOutput) {
        ensureOpen();
        if (!output.isDirect() || output.isReadOnly()) throw new IllegalArgumentException("Native JSON requires a writable direct buffer");
        return Math.toIntExact(NativeDubboBridge.projectJsonList(handle, schema, output, offset, maxItems, maxOutput));
    }

    NativeResponse projectJsonList(NativeJsonSchema schema, int maxItems, int maxOutput) {
        ensureOpen();
        return NativeDubboBridge.takeResponse(NativeDubboBridge.projectJsonList(handle, schema, null, 0, maxItems, maxOutput));
    }

    void attachTo(Hessian2Input input, int maxCollectionItems) {
        ensureOpen();
        // Hessian2Input creates its own cursor; intermediate public views are unnecessary.
        input.attachReadOnly(body, body.capacity(), maxCollectionItems);
    }

    @Override
    public void close() {
        long value = handle;
        if (value != 0) {
            handle = 0;
            NativeDubboBridge.releaseResponse(value);
        }
    }

    private void ensureOpen() {
        if (handle == 0) {
            throw new IllegalStateException("Native response is closed");
        }
    }
}
