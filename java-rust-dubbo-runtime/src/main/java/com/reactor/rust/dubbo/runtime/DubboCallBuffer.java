package com.reactor.rust.dubbo.runtime;

import java.nio.ByteBuffer;

public final class DubboCallBuffer implements AutoCloseable {
    private static final int MIN_INLINE_RESPONSE_BYTES = 4096;

    private final DubboCallBufferPool owner;
    private final Hessian2Output output = new Hessian2Output();
    private final Hessian2Input input = new Hessian2Input();
    private final int initialBytes;
    private ByteBuffer request;
    private ByteBuffer response;
    private NativeResponse inlineResponse;
    private boolean inlineResponseInUse;
    private boolean leased;

    DubboCallBuffer(DubboCallBufferPool owner, int initialBytes) {
        this.owner = owner;
        this.initialBytes = initialBytes;
        request = ByteBuffer.allocateDirect(initialBytes);
    }

    void lease() {
        if (leased) {
            throw new IllegalStateException("Dubbo call buffer is already leased");
        }
        leased = true;
        output.attach(request, 0);
    }

    public Hessian2Output output() {
        ensureLeased();
        return output;
    }

    public Hessian2Input responseInput(NativeResponse response, int maxCollectionItems) {
        ensureLeased();
        response.attachTo(input, maxCollectionItems);
        return input;
    }

    ByteBuffer tryAcquireInlineResponseBuffer() {
        ensureLeased();
        if (inlineResponseInUse) {
            return null;
        }
        ByteBuffer existing = response;
        if (existing == null) {
            existing = ByteBuffer.allocateDirect(Math.max(initialBytes, MIN_INLINE_RESPONSE_BYTES));
            response = existing;
            inlineResponse = NativeResponse.reusableInline(this, existing);
        }
        return existing;
    }

    NativeResponse openInlineResponse(int status, int length) {
        ensureLeased();
        inlineResponseInUse = true;
        inlineResponse.resetInline(status, length);
        return inlineResponse;
    }

    void releaseInlineResponse() {
        inlineResponseInUse = false;
    }

    ByteBuffer requestBuffer() {
        ensureLeased();
        request = output.buffer();
        return request;
    }

    int requestLength() {
        ensureLeased();
        return output.position();
    }

    int capacity() {
        return request.capacity();
    }

    @Override
    public void close() {
        if (leased) {
            input.detach();
            output.detach();
            if (inlineResponse != null) {
                inlineResponse.forceCloseInline();
            }
            inlineResponseInUse = false;
            leased = false;
            owner.release(this);
        }
    }

    private void ensureLeased() {
        if (!leased) {
            throw new IllegalStateException("Dubbo call buffer is not leased");
        }
    }
}
