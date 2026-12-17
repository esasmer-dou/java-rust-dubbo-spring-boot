package com.reactor.rust.dubbo.runtime;

import java.nio.ByteBuffer;

public final class NativeResponse implements AutoCloseable {
    private long handle;
    private int status;
    private ByteBuffer body;
    private final boolean inline;
    private final DubboCallBuffer inlineOwner;
    private int inlineLength;
    private boolean inlineOpen;
    private final int lazyLength;
    private final int fastKind;

    NativeResponse(long handle, int status, ByteBuffer body) {
        this.handle = handle;
        this.status = status;
        // JNI transfers this private buffer descriptor; only borrowed read-only views escape.
        this.body = body;
        this.inline = false;
        this.inlineOwner = null;
        this.lazyLength = body.remaining();
        this.fastKind = 0;
    }

    NativeResponse(long handle, int status, int bodyLength, int fastKind) {
        this.handle = handle;
        this.status = status;
        this.body = null;
        this.inline = false;
        this.inlineOwner = null;
        this.lazyLength = bodyLength;
        this.fastKind = fastKind;
    }

    static NativeResponse reusableInline(DubboCallBuffer owner, ByteBuffer buffer) {
        return new NativeResponse(owner, buffer);
    }

    private NativeResponse(DubboCallBuffer owner, ByteBuffer buffer) {
        this.handle = 0L;
        this.status = 0;
        this.body = buffer;
        this.inline = true;
        this.inlineOwner = owner;
        this.lazyLength = 0;
        this.fastKind = 0;
    }

    int fastKind() {
        return fastKind;
    }

    void resetInline(int status, int length) {
        this.status = status;
        this.inlineLength = length;
        this.inlineOpen = true;
    }

    void forceCloseInline() {
        this.inlineOpen = false;
    }

    public int status() {
        return status;
    }

    public ByteBuffer body() {
        ensureOpen();
        if (inline) {
            return body.duplicate().position(0).limit(inlineLength).asReadOnlyBuffer();
        }
        return ensureBody().asReadOnlyBuffer();
    }

    int bodyLength() {
        ensureOpen();
        if (inline) {
            return inlineLength;
        }
        return body != null ? body.remaining() : lazyLength;
    }

    private ByteBuffer ensureBody() {
        ByteBuffer current = body;
        if (current == null) {
            current = NativeDubboBridge.fetchResponseBuffer(handle);
            body = current;
        }
        return current;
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
        if (inline) {
            input.attachDirect(body, inlineLength, maxCollectionItems);
            return;
        }
        ByteBuffer current = ensureBody();
        // Hessian2Input creates its own cursor; intermediate public views are unnecessary.
        input.attachReadOnly(current, current.capacity(), maxCollectionItems);
    }

    @Override
    public void close() {
        if (inline) {
            if (inlineOpen) {
                inlineOpen = false;
                if (inlineOwner != null) {
                    inlineOwner.releaseInlineResponse();
                }
            }
            return;
        }
        long value = handle;
        if (value != 0) {
            handle = 0;
            NativeDubboBridge.releaseResponse(value);
        }
    }

    private void ensureOpen() {
        if (inline ? !inlineOpen : handle == 0) {
            throw new IllegalStateException("Native response is closed");
        }
    }
}
