package com.reactor.rust.dubbo.runtime;

import java.nio.ByteBuffer;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReferenceArray;

public final class NativeDubboBridge {
    public static final int EXPECTED_ABI = 3;
    private static volatile boolean fastAsyncSupported = true;
    private static volatile boolean invokeIntoSupported = true;
    private static volatile boolean responseMetaSupported = true;

    /** Lazy async state holder so sync-only clients/providers never allocate 1024-slot tables or load Hessian2Input. */
    private static final class AsyncState {
        static final int FAST_CALL_SLOTS = 1024;
        static final int FAST_CALL_MASK = FAST_CALL_SLOTS - 1;
        static final AtomicLong NEXT_CALL_ID = new AtomicLong(1);
        static final AtomicReferenceArray<PendingAsyncCall<?>> FAST_CALLS =
                new AtomicReferenceArray<>(FAST_CALL_SLOTS);
        static final ConcurrentHashMap<Long, PendingAsyncCall<?>> OVERFLOW_CALLS =
                new ConcurrentHashMap<>();
        static final ThreadLocal<Hessian2Input> CALLBACK_INPUTS = new ThreadLocal<>() {
            @Override
            protected Hessian2Input initialValue() {
                return new Hessian2Input();
            }
        };
    }

    private NativeDubboBridge() {
    }

    public static void ensureLoaded() {
        Holder.ensureCompatible();
    }

    public static void configure(DubboRuntimeOptions options) {
        ensureLoaded();
        nativeConfigure(options.ioWorkers(), options.callbackWorkers(),
                options.callbackQueueCapacity(), options.threadStackBytes());
    }

    public static int createClient(String service, String group, String version, String providers,
                                   int connectionsPerEndpoint, int commandQueueCapacity,
                                   int maxInFlight, int heartbeatIntervalMs,
                                   int maxPayloadBytes) {
        ensureLoaded();
        return nativeCreateClient(service, group, version, providers, connectionsPerEndpoint,
                commandQueueCapacity, maxInFlight, heartbeatIntervalMs, maxPayloadBytes);
    }

    public static void registerMethod(int clientId, int methodId, String method, String descriptor) {
        ensureLoaded();
        nativeRegisterMethod(clientId, methodId, method, descriptor);
    }

    public static void registerScalarMethod(int clientId, int methodId, String method, String descriptor) {
        ensureLoaded();
        try {
            nativeRegisterScalarMethod(clientId, methodId, method, descriptor);
        } catch (UnsatisfiedLinkError missing) {
            throw new DubboNativeException("Generated native scalar arguments require a native binary "
                    + "with nativeRegisterScalarMethod; no Java codec fallback was attempted", missing);
        }
    }

    public static void registerIntMethod(int clientId, int methodId, String method, String descriptor) {
        ensureLoaded();
        try {
            nativeRegisterIntMethod(clientId, methodId, method, descriptor);
        } catch (UnsatisfiedLinkError missing) {
            throw new DubboNativeException("Generated native int arguments require a native binary "
                    + "with nativeRegisterIntMethod; no Java codec fallback was attempted", missing);
        }
    }

    public static NativeResponse invokeInt(int clientId, int methodId, int value, int timeoutMs) {
        ensureLoaded();
        long handle = nativeInvokeInt(clientId, methodId, value, timeoutMs);
        if (handle <= 0) {
            throw new DubboNativeException("Native Dubbo invocation failed without a response handle");
        }
        return takeResponse(handle);
    }

    static NativeResponse invokeIntLazy(int clientId, int methodId, int value, int timeoutMs, int maxItems) {
        ensureLoaded();
        long handle = nativeInvokeInt(clientId, methodId, value, timeoutMs);
        if (handle <= 0) {
            throw new DubboNativeException("Native Dubbo invocation failed without a response handle");
        }
        return takeLazyResponse(handle, maxItems);
    }

    public static NativeResponse invoke(int clientId, int methodId, ByteBuffer request,
                                        int requestLength, int timeoutMs) {
        ensureLoaded();
        if (!request.isDirect()) {
            throw new IllegalArgumentException("request must be a direct ByteBuffer");
        }
        long handle = nativeInvoke(clientId, methodId, request, requestLength, timeoutMs);
        if (handle <= 0) {
            throw new DubboNativeException("Native Dubbo invocation failed without a response handle");
        }
        return takeResponse(handle);
    }

    static NativeResponse invokeLazy(int clientId, int methodId, ByteBuffer request,
                                     int requestLength, int timeoutMs, int maxItems) {
        ensureLoaded();
        if (!request.isDirect()) {
            throw new IllegalArgumentException("request must be a direct ByteBuffer");
        }
        long handle = nativeInvoke(clientId, methodId, request, requestLength, timeoutMs);
        if (handle <= 0) {
            throw new DubboNativeException("Native Dubbo invocation failed without a response handle");
        }
        return takeLazyResponse(handle, maxItems);
    }

    /**
     * Single-JNI-call sync fast path writing directly into {@code responseOut} when the payload fits.
     * Returns a negative packed {@code (1L<<63 | status<<32 | len)} on inline hit, a positive
     * {@code NativeResponse} handle on overflow, or {@code 0L} when the loaded native library does
     * not export {@code nativeInvokeInto} (caller falls back to {@link #invoke}).
     */
    static long invokeInto(int clientId, int methodId, ByteBuffer request,
                           int requestLength, ByteBuffer responseOut, int timeoutMs) {
        if (!invokeIntoSupported) {
            return 0L;
        }
        ensureLoaded();
        if (!request.isDirect() || !responseOut.isDirect()) {
            throw new IllegalArgumentException("request and responseOut must be direct ByteBuffers");
        }
        try {
            long result = nativeInvokeInto(clientId, methodId, request, requestLength, responseOut, timeoutMs);
            if (result == 0L) {
                throw new DubboNativeException("Native Dubbo invocation failed without a response");
            }
            return result;
        } catch (UnsatisfiedLinkError missing) {
            invokeIntoSupported = false;
            return 0L;
        }
    }

    public static void invokeAsync(int clientId, int methodId, ByteBuffer request,
                                   int requestLength, int timeoutMs,
                                   NativeDubboAsyncCallback callback) {
        ensureLoaded();
        if (!request.isDirect()) {
            throw new IllegalArgumentException("request must be a direct ByteBuffer");
        }
        if (callback == null) {
            throw new IllegalArgumentException("callback must not be null");
        }
        nativeInvokeAsync(clientId, methodId, request, requestLength, timeoutMs, callback);
    }

    static <T> CompletableFuture<T> invokeAsyncFast(
            int clientId, int methodId, ByteBuffer request, int requestLength,
            int timeoutMs, int maxCollectionItems, NativeResponseDecoder<T> decoder) {
        if (!fastAsyncSupported) {
            return null;
        }
        ensureLoaded();
        if (!request.isDirect()) {
            throw new IllegalArgumentException("request must be a direct ByteBuffer");
        }
        long callId = AsyncState.NEXT_CALL_ID.getAndIncrement();
        PendingAsyncCall<T> pending = new PendingAsyncCall<>(callId, maxCollectionItems, decoder);
        registerPendingAsyncCall(pending);
        try {
            nativeInvokeAsyncById(clientId, methodId, request, requestLength, timeoutMs, callId);
            return pending;
        } catch (UnsatisfiedLinkError missing) {
            takePendingAsyncCall(callId);
            fastAsyncSupported = false;
            return null;
        } catch (Throwable error) {
            takePendingAsyncCall(callId);
            pending.completeExceptionally(error);
            return pending;
        }
    }

    private static void registerPendingAsyncCall(PendingAsyncCall<?> pending) {
        int slot = (int) pending.callId & AsyncState.FAST_CALL_MASK;
        if (!AsyncState.FAST_CALLS.compareAndSet(slot, null, pending)) {
            AsyncState.OVERFLOW_CALLS.put(pending.callId, pending);
        }
    }

    private static PendingAsyncCall<?> takePendingAsyncCall(long callId) {
        int slot = (int) callId & AsyncState.FAST_CALL_MASK;
        PendingAsyncCall<?> candidate = AsyncState.FAST_CALLS.get(slot);
        if (candidate != null && candidate.callId == callId
                && AsyncState.FAST_CALLS.compareAndSet(slot, candidate, null)) {
            return candidate;
        }
        return takePendingAsyncCallSlow(callId);
    }

    private static PendingAsyncCall<?> takePendingAsyncCallSlow(long callId) {
        return AsyncState.OVERFLOW_CALLS.isEmpty() ? null : AsyncState.OVERFLOW_CALLS.remove(callId);
    }

    /** Invoked by native callback workers when a response fits in the worker-pinned slab. */
    static void onAsyncCompleteInline(long callId, int status, ByteBuffer slab, int length) {
        PendingAsyncCall<?> call = takePendingAsyncCall(callId);
        if (call == null) {
            return;
        }
        Hessian2Input input = AsyncState.CALLBACK_INPUTS.get();
        try {
            input.attachDirect(slab, length, call.maxCollectionItems);
            call.completeFromInput(status, input);
        } catch (Throwable error) {
            call.completeExceptionally(error);
        } finally {
            input.detach();
        }
    }

    /** Invoked by native callback workers for responses larger than the worker-pinned slab. */
    static void onAsyncCompleteHandle(long callId, long responseHandle) {
        PendingAsyncCall<?> call = takePendingAsyncCall(callId);
        if (call == null) {
            releaseResponse(responseHandle);
            return;
        }
        Hessian2Input input = AsyncState.CALLBACK_INPUTS.get();
        try (NativeResponse response = takeResponse(responseHandle)) {
            response.attachTo(input, call.maxCollectionItems);
            call.completeFromInput(response.status(), input);
        } catch (Throwable error) {
            call.completeExceptionally(error);
        } finally {
            input.detach();
        }
    }

    /** Invoked by native callback workers when an async invocation fails or times out. */
    static void onAsyncFail(long callId, String message) {
        PendingAsyncCall<?> call = takePendingAsyncCall(callId);
        if (call != null) {
            call.completeExceptionally(new DubboNativeException(message));
        }
    }

    private static final class PendingAsyncCall<T> extends CompletableFuture<T> {
        final long callId;
        final int maxCollectionItems;
        final NativeResponseDecoder<T> decoder;

        PendingAsyncCall(long callId, int maxCollectionItems, NativeResponseDecoder<T> decoder) {
            this.callId = callId;
            this.maxCollectionItems = maxCollectionItems;
            this.decoder = decoder;
        }

        void completeFromInput(int status, Hessian2Input input) {
            if (status != 20) {
                failFromStatus(status, input);
                return;
            }
            complete(decoder.decode(input));
        }

        private void failFromStatus(int status, Hessian2Input input) {
            String message;
            try {
                message = input.readString();
            } catch (RuntimeException ignored) {
                message = "Dubbo provider returned status " + status;
            }
            completeExceptionally(new DubboNativeException(message));
        }
    }

    public static void closeClient(int clientId) {
        if (clientId > 0 && Holder.loaded) {
            nativeCloseClient(clientId);
        }
    }

    public static boolean clientReady(int clientId) {
        ensureLoaded();
        return nativeClientReady(clientId);
    }

    static void releaseResponse(long handle) {
        if (handle > 0 && Holder.loaded) {
            nativeReleaseResponse(handle);
        }
    }

    static int writeScalarJsonList(long handle, ByteBuffer output, int offset, int scalar,
                                  int maxItems, int maxOutputBytes) {
        ensureLoaded();
        try {
            return nativeWriteScalarJsonList(handle, output, offset, output.limit(), scalar,
                    maxItems, maxOutputBytes);
        } catch (UnsatisfiedLinkError missing) {
            throw new DubboNativeException("Native scalar JSON requires an updated ABI 3 binary "
                    + "with nativeWriteScalarJsonList; no Java codec fallback was attempted", missing);
        }
    }

    private static native int nativeWriteScalarJsonList(long handle, ByteBuffer output,
            int offset, int outputLimit, int scalar, int maxItems, int maxOutputBytes);

    public static long startProvider(int port, int ioWorkers, int businessWorkers,
                                     int queueCapacity, int maxPayloadBytes, int requestTimeoutMs,
                                     NativeDubboDispatcher dispatcher) {
        ensureLoaded();
        return nativeStartProvider(port, ioWorkers, businessWorkers, queueCapacity,
                maxPayloadBytes, requestTimeoutMs, dispatcher);
    }

    public static void registerProviderMethod(int serviceId, int methodId, String service,
                                              String group, String version, String method,
                                              String descriptor, String executor,
                                              int maxConcurrent) {
        registerProviderMethod(serviceId, methodId, service, group, version, method, descriptor,
                executor, maxConcurrent, 0);
    }

    public static void registerProviderMethod(int serviceId, int methodId, String service,
                                              String group, String version, String method,
                                              String descriptor, String executor,
                                              int maxConcurrent, int timeoutMs) {
        if (timeoutMs < 0) throw new IllegalArgumentException("timeoutMs must not be negative");
        ensureLoaded();
        if (timeoutMs == 0) {
            nativeRegisterProviderMethod(serviceId, methodId, service, group, version, method,
                    descriptor, executor == null ? "" : executor, maxConcurrent);
        } else {
            try {
                nativeRegisterProviderMethodWithTimeout(serviceId, methodId, service, group, version, method,
                        descriptor, executor == null ? "" : executor, maxConcurrent, timeoutMs);
            } catch (UnsatisfiedLinkError missingCapability) {
                throw new DubboNativeException("Method deadlines require an updated rust_dubbo DLL/SO; "
                        + "the loaded ABI 3 binary does not provide this additive capability", missingCapability);
            }
        }
    }

    public static ByteBuffer growProviderResponse(long responseHandle, int requiredBytes) {
        ByteBuffer buffer = nativeGrowProviderResponse(responseHandle, requiredBytes);
        if (buffer == null) {
            throw new DubboNativeException("Native provider response buffer growth failed");
        }
        return buffer;
    }

    public static boolean completeProviderResponse(long responseHandle, int responseLength) {
        return nativeCompleteProviderResponse(responseHandle, responseLength);
    }

    public static boolean failProviderResponse(long responseHandle, String message) {
        return nativeFailProviderResponse(responseHandle,
                message == null || message.isBlank() ? "asynchronous provider call failed" : message);
    }

    public static void stopProvider(long providerHandle, int drainTimeoutMs) {
        if (providerHandle > 0 && Holder.loaded) {
            nativeStopProvider(providerHandle, drainTimeoutMs);
        }
    }

    public static String metricsJson() {
        ensureLoaded();
        return nativeMetricsJson();
    }

    static NativeResponse takeLazyResponse(long handle, int maxItems) {
        if (handle <= 0) {
            throw new DubboNativeException("Native Dubbo response handle is invalid");
        }
        if (!responseMetaSupported) {
            return takeResponse(handle);
        }
        boolean transferred = false;
        try {
            long packed;
            try {
                packed = nativeResponseMeta(handle, maxItems);
            } catch (UnsatisfiedLinkError olderNative) {
                responseMetaSupported = false;
                NativeResponse fallback = takeResponse(handle);
                transferred = true;
                return fallback;
            }
            if (packed == 0L) {
                NativeResponse fallback = takeResponse(handle);
                transferred = true;
                return fallback;
            }
            int fastKind = (int) ((packed >>> 48) & 0xFL);
            int status = (int) ((packed >>> 32) & 0xFFFFL);
            int length = (int) (packed & 0xFFFF_FFFFL);
            NativeResponse response = new NativeResponse(handle, status, length, fastKind);
            transferred = true;
            return response;
        } finally {
            if (!transferred) nativeReleaseResponse(handle);
        }
    }

    static ByteBuffer fetchResponseBuffer(long handle) {
        ByteBuffer body = nativeResponseBuffer(handle);
        if (body == null) {
            throw new DubboNativeException("Native Dubbo response body is unavailable");
        }
        return body;
    }

    static NativeResponse takeResponse(long handle) {
        if (handle <= 0) {
            throw new DubboNativeException("Native Dubbo response handle is invalid");
        }
        boolean transferred = false;
        try {
            int status = nativeResponseStatus(handle);
            ByteBuffer body = nativeResponseBuffer(handle);
            if (body == null) throw new DubboNativeException("Native Dubbo response body is unavailable");
            NativeResponse response = new NativeResponse(handle, status, body);
            transferred = true;
            return response;
        } finally {
            // JNI exposure or Java wrapper allocation must not abandon a native lease.
            if (!transferred) nativeReleaseResponse(handle);
        }
    }

    private static final class Holder {
        private static volatile boolean loaded;

        private static void ensureCompatible() {
            if (loaded) {
                return;
            }
            synchronized (Holder.class) {
                if (!loaded) {
                    NativeLibraryLoader.load();
                    int actual = nativeAbiVersion();
                    if (actual != EXPECTED_ABI) {
                        throw new DubboNativeException(
                                "Native Dubbo ABI mismatch: Java=" + EXPECTED_ABI + ", native=" + actual);
                    }
                    loaded = true;
                }
            }
        }
    }

    static long projectJsonList(long handle, NativeJsonSchema schema, ByteBuffer output,
            int offset, int maxItems, int maxOutput) {
        try {
            return nativeProjectJsonList(handle, schema.program(), output, offset,
                    output == null ? 0 : output.limit(), maxItems, maxOutput);
        } catch (UnsatisfiedLinkError error) {
            throw new DubboNativeException("Native JSON schema export is missing; use the coordinated ABI 3 native library", error);
        }
    }

    private static native long nativeProjectJsonList(long handle, ByteBuffer schema, ByteBuffer output,
            int offset, int limit, int maxItems, int maxOutput);

    private static native int nativeAbiVersion();
    private static native void nativeConfigure(int ioWorkers, int callbackWorkers,
                                               int callbackQueueCapacity, int threadStackBytes);
    private static native int nativeCreateClient(String service, String group, String version,
                                                  String providers, int connectionsPerEndpoint,
                                                  int commandQueueCapacity,
                                                  int maxInFlight, int heartbeatIntervalMs,
                                                  int maxPayloadBytes);
    private static native void nativeRegisterMethod(int clientId, int methodId,
                                                    String method, String descriptor);
    private static native long nativeInvoke(int clientId, int methodId, ByteBuffer request,
                                            int requestLength, int timeoutMs);
    private static native long nativeInvokeInto(int clientId, int methodId, ByteBuffer request,
                                                int requestLength, ByteBuffer responseOut,
                                                int timeoutMs);
    private static native void nativeInvokeAsync(int clientId, int methodId, ByteBuffer request,
                                                 int requestLength, int timeoutMs,
                                                 NativeDubboAsyncCallback callback);
    private static native void nativeInvokeAsyncById(int clientId, int methodId, ByteBuffer request,
                                                     int requestLength, int timeoutMs,
                                                     long callId);
    private static native void nativeRegisterScalarMethod(int clientId, int methodId,
                                                           String method, String descriptor);
    private static native void nativeRegisterIntMethod(int clientId, int methodId,
                                                        String method, String descriptor);
    private static native long nativeInvokeInt(int clientId, int methodId, int value, int timeoutMs);
    private static native long nativeResponseMeta(long responseHandle, int maxItems);
    private static native int nativeResponseStatus(long responseHandle);
    private static native ByteBuffer nativeResponseBuffer(long responseHandle);
    private static native void nativeReleaseResponse(long responseHandle);
    private static native void nativeCloseClient(int clientId);
    private static native boolean nativeClientReady(int clientId);
    private static native long nativeStartProvider(int port, int ioWorkers, int businessWorkers,
                                                   int queueCapacity, int maxPayloadBytes,
                                                   int requestTimeoutMs,
                                                   NativeDubboDispatcher dispatcher);
    private static native void nativeRegisterProviderMethod(int serviceId, int methodId,
                                                            String service, String group,
                                                            String version, String method,
                                                            String descriptor, String executor,
                                                            int maxConcurrent);
    private static native ByteBuffer nativeGrowProviderResponse(long responseHandle,
                                                                int requiredBytes);
    private static native void nativeRegisterProviderMethodWithTimeout(int serviceId, int methodId,
            String service, String group, String version, String method, String descriptor,
            String executor, int maxConcurrent, int timeoutMs);
    private static native boolean nativeCompleteProviderResponse(long responseHandle,
                                                                 int responseLength);
    private static native boolean nativeFailProviderResponse(long responseHandle, String message);
    private static native void nativeStopProvider(long providerHandle, int drainTimeoutMs);
    private static native String nativeMetricsJson();
}
