package com.reactor.rust.dubbo.runtime;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReferenceArray;

public final class DubboCallBufferPool {
    private final AtomicReferenceArray<DubboCallBuffer> slots;
    private final AtomicInteger retained = new AtomicInteger();
    private final int initialBytes;
    private final int maxRetainedBuffers;
    private final int maxRetainedBytes;

    public DubboCallBufferPool(int initialBytes, int maxRetainedBuffers, int maxRetainedBytes) {
        if (initialBytes <= 0 || maxRetainedBuffers < 0 || maxRetainedBytes < initialBytes) {
            throw new IllegalArgumentException("Invalid Dubbo call buffer pool limits");
        }
        this.initialBytes = initialBytes;
        this.maxRetainedBuffers = maxRetainedBuffers;
        this.maxRetainedBytes = maxRetainedBytes;
        this.slots = maxRetainedBuffers > 0 ? new AtomicReferenceArray<>(maxRetainedBuffers) : null;
    }

    public DubboCallBuffer acquire() {
        DubboCallBuffer buffer = null;
        AtomicReferenceArray<DubboCallBuffer> table = slots;
        if (table != null && retained.get() > 0) {
            int len = table.length();
            int start = (int) Math.floorMod(Thread.currentThread().threadId(), len);
            for (int i = 0; i < len; i++) {
                int idx = start + i;
                if (idx >= len) {
                    idx -= len;
                }
                DubboCallBuffer candidate = table.get(idx);
                if (candidate != null && table.compareAndSet(idx, candidate, null)) {
                    retained.decrementAndGet();
                    buffer = candidate;
                    break;
                }
            }
        }
        if (buffer == null) {
            buffer = new DubboCallBuffer(this, initialBytes);
        }
        buffer.lease();
        return buffer;
    }

    void release(DubboCallBuffer buffer) {
        AtomicReferenceArray<DubboCallBuffer> table = slots;
        if (table == null || buffer.capacity() > maxRetainedBytes) {
            return;
        }
        int len = table.length();
        int start = (int) Math.floorMod(Thread.currentThread().threadId(), len);
        for (int i = 0; i < len; i++) {
            int idx = start + i;
            if (idx >= len) {
                idx -= len;
            }
            if (table.get(idx) == null && table.compareAndSet(idx, null, buffer)) {
                retained.incrementAndGet();
                return;
            }
        }
    }

    public int retainedBuffers() {
        return Math.max(0, retained.get());
    }
}
