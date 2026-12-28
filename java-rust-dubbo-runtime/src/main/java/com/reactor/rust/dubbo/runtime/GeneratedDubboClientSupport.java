package com.reactor.rust.dubbo.runtime;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReferenceArray;

public abstract class GeneratedDubboClientSupport {
    public static final int RESPONSE_WITH_EXCEPTION = 0;
    public static final int RESPONSE_VALUE = 1;
    public static final int RESPONSE_NULL_VALUE = 2;
    public static final int RESPONSE_WITH_EXCEPTION_WITH_ATTACHMENTS = 3;
    public static final int RESPONSE_VALUE_WITH_ATTACHMENTS = 4;
    public static final int RESPONSE_NULL_VALUE_WITH_ATTACHMENTS = 5;

    private final int clientId;
    private final int timeoutMs;
    private final int maxCollectionItems;
    private final DubboCallBufferPool buffers;
    private final int asyncInputPoolSize;
    private final int asyncInputsMask;
    private volatile AtomicReferenceArray<Hessian2Input> asyncInputs;

    protected GeneratedDubboClientSupport(int clientId, int timeoutMs, int maxCollectionItems,
                                          int initialBufferBytes, int retainedBuffers,
                                          int maxRetainedBufferBytes) {
        this.clientId = clientId;
        this.timeoutMs = timeoutMs;
        this.maxCollectionItems = maxCollectionItems;
        buffers = new DubboCallBufferPool(initialBufferBytes, retainedBuffers,
                maxRetainedBufferBytes);
        int poolSize = asyncInputPoolSize(retainedBuffers);
        asyncInputPoolSize = poolSize;
        asyncInputsMask = poolSize - 1;
    }

    private AtomicReferenceArray<Hessian2Input> asyncInputsPool() {
        AtomicReferenceArray<Hessian2Input> pool = asyncInputs;
        if (pool == null) {
            synchronized (this) {
                pool = asyncInputs;
                if (pool == null) {
                    pool = new AtomicReferenceArray<>(asyncInputPoolSize);
                    asyncInputs = pool;
                }
            }
        }
        return pool;
    }

    private static int asyncInputPoolSize(int retainedBuffers) {
        int clamped = Math.max(4, Math.min(32, retainedBuffers <= 0 ? 4 : retainedBuffers));
        int size = 1;
        while (size < clamped) {
            size <<= 1;
        }
        return size;
    }

    private Hessian2Input borrowAsyncInput() {
        AtomicReferenceArray<Hessian2Input> pool = asyncInputsPool();
        int start = (int) Thread.currentThread().threadId() & asyncInputsMask;
        int len = pool.length();
        for (int i = 0; i < len; i++) {
            Hessian2Input pooled = pool.getAndSet((start + i) & asyncInputsMask, null);
            if (pooled != null) {
                return pooled;
            }
        }
        return new Hessian2Input();
    }

    private void releaseAsyncInput(Hessian2Input input) {
        input.detach();
        AtomicReferenceArray<Hessian2Input> pool = asyncInputsPool();
        int start = (int) Thread.currentThread().threadId() & asyncInputsMask;
        int len = pool.length();
        for (int i = 0; i < len; i++) {
            if (pool.compareAndSet((start + i) & asyncInputsMask, null, input)) {
                return;
            }
        }
    }

    protected final DubboCallBuffer acquireCallBuffer() {
        return buffers.acquire();
    }

    protected final NativeResponse invoke(int methodId, DubboCallBuffer call) {
        return invoke(methodId, call, 0);
    }

    /** Uses the configured client timeout when {@code methodTimeoutMs} is zero. */
    protected final NativeResponse invoke(int methodId, DubboCallBuffer call, int methodTimeoutMs) {
        int timeout = effectiveTimeout(methodTimeoutMs, timeoutMs);
        java.nio.ByteBuffer responseOut = call.tryAcquireInlineResponseBuffer();
        if (responseOut != null) {
            long packed = NativeDubboBridge.invokeInto(clientId, methodId, call.requestBuffer(),
                    call.requestLength(), responseOut, timeout);
            if (packed < 0L) {
                int status = (int) ((packed >>> 32) & 0xFFFFL);
                int length = (int) (packed & 0xFFFF_FFFFL);
                return call.openInlineResponse(status, length);
            }
            if (packed > 0L) {
                return NativeDubboBridge.takeResponse(packed);
            }
        }
        return NativeDubboBridge.invoke(clientId, methodId, call.requestBuffer(),
                call.requestLength(), timeout);
    }

    private NativeResponse invokeOwned(int methodId, DubboCallBuffer call, int methodTimeoutMs) {
        return NativeDubboBridge.invoke(clientId, methodId, call.requestBuffer(),
                call.requestLength(), effectiveTimeout(methodTimeoutMs, timeoutMs));
    }

    static int effectiveTimeout(int methodTimeoutMs, int configuredTimeoutMs) {
        if (methodTimeoutMs < 0) {
            throw new IllegalArgumentException("methodTimeoutMs must not be negative");
        }
        return methodTimeoutMs == 0 ? configuredTimeoutMs : methodTimeoutMs;
    }

    protected final Hessian2Input responseInput(NativeResponse response, DubboCallBuffer call) {
        if (response.status() != 20) {
            Hessian2Input error = call.responseInput(response, maxCollectionItems);
            String message;
            try {
                message = error.readString();
            } catch (RuntimeException ignored) {
                message = "Dubbo provider returned status " + response.status();
            }
            throw new DubboNativeException(message);
        }
        return call.responseInput(response, maxCollectionItems);
    }

    protected final <E> List<E> invokeStreamedList(
            int methodId, DubboCallBuffer call, NativeResponseDecoder<E> itemDecoder) {
        return invokeStreamedList(methodId, call, 0, itemDecoder);
    }

    /**
     * Limits the wait for the complete native response frame, not subsequent list consumption.
     * A zero method timeout inherits the configured client timeout. This does not impose a
     * provider execution deadline or cancel business work already running at the provider.
     */
    protected final <E> List<E> invokeStreamedList(
            int methodId, DubboCallBuffer call, int methodTimeoutMs,
            NativeResponseDecoder<E> itemDecoder) {
        NativeResponse response = invokeOwned(methodId, call, methodTimeoutMs);
        Hessian2Input input = new Hessian2Input();
        boolean ownershipTransferred = false;
        try {
            Hessian2Input current = responseInput(response, input);
            int responseFlag = requireValueResponse(current);
            if (isNullResponse(responseFlag) || current.readNull()) {
                return null;
            }
            int size = current.readListStart();
            List<E> result = new NativeStreamingResultList<>(
                    response, current, size, itemDecoder);
            ownershipTransferred = true;
            return result;
        } finally {
            if (!ownershipTransferred) {
                input.detach();
                response.close();
            }
        }
    }

    protected final <E> List<E> invokeDirectJsonList(
            int methodId, DubboCallBuffer call, NativeResponseDecoder<E> itemDecoder, Hessian2JsonWriter itemWriter) {
        return invokeDirectJsonList(methodId, call, 0, itemDecoder, itemWriter);
    }

    /**
     * Limits the wait for the complete native response frame, not subsequent JSON projection,
     * result consumption or HTTP output. A zero method timeout inherits the client timeout;
     * it is not a provider execution deadline or an output deadline.
     */
    protected final <E> List<E> invokeDirectJsonList(
            int methodId, DubboCallBuffer call, int methodTimeoutMs,
            NativeResponseDecoder<E> itemDecoder, Hessian2JsonWriter itemWriter) {
        NativeResponsePolicy.requireCurrent();
        NativeResponse response = invokeOwned(methodId, call, methodTimeoutMs);
        return directJsonList(response, itemDecoder, itemWriter);
    }

    /** The native method encodes the primitive without borrowing a Java request buffer. */
    protected final <E> List<E> invokeIntDirectJsonList(
            int methodId, int value, int methodTimeoutMs,
            NativeResponseDecoder<E> itemDecoder, Hessian2JsonWriter itemWriter) {
        int timeout = effectiveTimeout(methodTimeoutMs, timeoutMs);
        NativeResponsePolicy.requireCurrent();
        NativeResponse response = NativeDubboBridge.invokeInt(clientId, methodId, value, timeout);
        return directJsonList(response, itemDecoder, itemWriter);
    }

    private <E> List<E> directJsonList(NativeResponse response,
            NativeResponseDecoder<E> itemDecoder, Hessian2JsonWriter itemWriter) {
        return directJsonList(response, itemDecoder, itemWriter, null);
    }

    protected final <E> List<E> invokeNativeJsonList(int methodId, DubboCallBuffer call, int methodTimeoutMs,
            NativeResponseDecoder<E> decoder, Hessian2JsonWriter writer, NativeJsonSchema schema) {
        NativeResponsePolicy.requireCurrent();
        NativeResponse response = NativeDubboBridge.invokeLazy(clientId, methodId, call.requestBuffer(),
                call.requestLength(), effectiveTimeout(methodTimeoutMs, timeoutMs), maxCollectionItems);
        return nativeJsonList(response, decoder, writer, schema);
    }

    protected final <E> List<E> invokeIntNativeJsonList(int methodId, int value, int methodTimeoutMs,
            NativeResponseDecoder<E> decoder, Hessian2JsonWriter writer, NativeJsonSchema schema) {
        NativeResponsePolicy.requireCurrent();
        NativeResponse response = NativeDubboBridge.invokeIntLazy(clientId, methodId, value,
                effectiveTimeout(methodTimeoutMs, timeoutMs), maxCollectionItems);
        return nativeJsonList(response, decoder, writer, schema);
    }

    private <E> List<E> nativeJsonList(NativeResponse response,
            NativeResponseDecoder<E> itemDecoder, Hessian2JsonWriter itemWriter, NativeJsonSchema schema) {
        int fastKind = response.fastKind();
        if (fastKind == 1) {
            response.close();
            return null;
        }
        if (fastKind == 2 || fastKind == 3) {
            return DirectJsonResults.openLazyNative(response, itemDecoder, schema, maxCollectionItems);
        }
        return directJsonList(response, itemDecoder, itemWriter, schema);
    }

    private <E> List<E> directJsonList(NativeResponse response,
            NativeResponseDecoder<E> itemDecoder, Hessian2JsonWriter itemWriter, NativeJsonSchema schema) {
        Hessian2Input input = null;
        boolean transferred = false;
        try {
            input = new Hessian2Input();
            responseInput(response, input);
            int flag = requireValueResponse(input);
            if (isNullResponse(flag) || input.readNull()) return null;
            List<E> result = schema == null
                    ? DirectJsonResults.open(input, itemDecoder, itemWriter,
                            NativeStreamingResultList.closeAction(response),
                            flag == RESPONSE_VALUE_WITH_ATTACHMENTS)
                    : DirectJsonResults.openNative(input, itemDecoder, itemWriter, response,
                            flag == RESPONSE_VALUE_WITH_ATTACHMENTS, schema, maxCollectionItems);
            transferred = true;
            return result;
        } finally {
            if (!transferred) {
                try { if (input != null) input.detach(); } finally { response.close(); }
            }
        }
    }

    protected final <T> CompletableFuture<T> invokeAsync(
            int methodId, DubboCallBuffer call, NativeResponseDecoder<T> decoder) {
        return invokeAsync(methodId, call, 0, decoder);
    }

    /** Uses the configured client timeout when {@code methodTimeoutMs} is zero. */
    protected final <T> CompletableFuture<T> invokeAsync(
            int methodId, DubboCallBuffer call, int methodTimeoutMs,
            NativeResponseDecoder<T> decoder) {
        int timeout;
        try {
            timeout = effectiveTimeout(methodTimeoutMs, timeoutMs);
        } catch (Throwable error) {
            return CompletableFuture.failedFuture(error);
        }
        CompletableFuture<T> fast = NativeDubboBridge.invokeAsyncFast(
                clientId, methodId, call.requestBuffer(), call.requestLength(),
                timeout, maxCollectionItems, decoder);
        if (fast != null) {
            return fast;
        }
        CompletableFuture<T> result = new CompletableFuture<>();
        NativeDubboAsyncCallback callback = new NativeDubboAsyncCallback() {
            @Override
            public void complete(long responseHandle) {
                Hessian2Input input = borrowAsyncInput();
                try (NativeResponse response = NativeDubboBridge.takeResponse(responseHandle)) {
                    Hessian2Input current = responseInput(response, input);
                    result.complete(decoder.decode(current));
                } catch (Throwable error) {
                    result.completeExceptionally(error);
                } finally {
                    releaseAsyncInput(input);
                }
            }

            @Override
            public void fail(String message) {
                result.completeExceptionally(new DubboNativeException(message));
            }
        };
        try {
            NativeDubboBridge.invokeAsync(clientId, methodId, call.requestBuffer(),
                    call.requestLength(), timeout, callback);
        } catch (Throwable error) {
            result.completeExceptionally(error);
        }
        return result;
    }

    private Hessian2Input responseInput(NativeResponse response, Hessian2Input input) {
        response.attachTo(input, maxCollectionItems);
        if (response.status() != 20) {
            String message;
            try {
                message = input.readString();
            } catch (RuntimeException ignored) {
                message = "Dubbo provider returned status " + response.status();
            }
            throw new DubboNativeException(message);
        }
        return input;
    }

    public static int requireValueResponse(Hessian2Input input) {
        int flag = input.readInt();
        if (flag == RESPONSE_WITH_EXCEPTION || flag == RESPONSE_WITH_EXCEPTION_WITH_ATTACHMENTS) {
            Object payload;
            try {
                payload = input.readDynamic();
            } catch (RuntimeException decodingFailure) {
                throw new DubboNativeException(
                        "Dubbo provider returned an unreadable business exception", decodingFailure);
            }
            throw DubboRemoteBusinessException.fromPayload(payload);
        }
        if (flag != RESPONSE_VALUE && flag != RESPONSE_VALUE_WITH_ATTACHMENTS
                && flag != RESPONSE_NULL_VALUE && flag != RESPONSE_NULL_VALUE_WITH_ATTACHMENTS) {
            throw new DubboCodecException("Unsupported Dubbo response flag " + flag);
        }
        return flag;
    }

    public static boolean isNullResponse(int flag) {
        return flag == RESPONSE_NULL_VALUE || flag == RESPONSE_NULL_VALUE_WITH_ATTACHMENTS;
    }
}
