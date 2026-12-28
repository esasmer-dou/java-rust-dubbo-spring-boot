package com.reactor.rust.dubbo.runtime;

import java.nio.ByteBuffer;

public abstract class GeneratedDubboProviderSupport implements NativeDubboDispatcher {
    private static final int MAX_PROVIDER_FAILURE_MESSAGE_CHARS = 4096;

    protected static final int ASYNC_PENDING = -1;
    private static final ThreadLocal<CodecContext> CODECS = new ThreadLocal<>() {
        @Override
        protected CodecContext initialValue() {
            return new CodecContext();
        }
    };
    private final int maxCollectionItems;

    private static final class AsyncOutputs {
        static final ThreadLocal<AsyncOutputHolder> POOL = new ThreadLocal<>() {
            @Override
            protected AsyncOutputHolder initialValue() {
                return new AsyncOutputHolder();
            }
        };
    }

    protected GeneratedDubboProviderSupport(int maxCollectionItems) {
        this.maxCollectionItems = maxCollectionItems;
    }

    protected final Hessian2Input requestInput(ByteBuffer request, int requestLength) {
        CodecContext context = CODECS.get();
        context.input.attachDirect(request, requestLength, maxCollectionItems);
        return context.input;
    }

    protected final Hessian2Output responseOutput(long responseHandle, ByteBuffer response) {
        CodecContext context = CODECS.get();
        context.output.attach(response, responseHandle);
        return context.output;
    }

    protected final void releaseCodecContext() {
        CodecContext context = CODECS.get();
        context.input.detach();
        context.output.detach();
    }

    protected static Hessian2Output borrowAsyncOutput() {
        AsyncOutputHolder holder = AsyncOutputs.POOL.get();
        if (!holder.inUse) {
            holder.inUse = true;
            return holder.output;
        }
        return new Hessian2Output();
    }

    protected static void releaseAsyncOutput(Hessian2Output output) {
        if (output == null) {
            return;
        }
        output.detach();
        AsyncOutputHolder holder = AsyncOutputs.POOL.get();
        if (holder.output == output) {
            holder.inUse = false;
        }
    }

    protected static void writeValueResponsePrefix(Hessian2Output output, Object value) {
        output.writeInt(value == null
                ? GeneratedDubboClientSupport.RESPONSE_NULL_VALUE
                : GeneratedDubboClientSupport.RESPONSE_VALUE);
    }

    protected static int writeBusinessExceptionResponse(Hessian2Output output, Throwable failure) {
        Throwable businessFailure = unwrapCompletionFailure(failure);
        if (businessFailure instanceof Error fatalFailure) {
            throw fatalFailure;
        }
        output.writeInt(GeneratedDubboClientSupport.RESPONSE_WITH_EXCEPTION);
        output.writeRemoteThrowable(businessFailure);
        return output.position();
    }

    protected static int rewriteAsBusinessExceptionResponse(
            Hessian2Output output, int responseStart, Throwable failure) {
        output.rewind(responseStart);
        return writeBusinessExceptionResponse(output, failure);
    }

    protected static void completeBusinessExceptionResponse(long responseHandle, Throwable failure) {
        Throwable businessFailure = unwrapCompletionFailure(failure);
        if (businessFailure instanceof Error) {
            NativeDubboBridge.failProviderResponse(responseHandle,
                    providerFailureMessage(businessFailure));
            return;
        }
        Hessian2Output output = borrowAsyncOutput();
        try {
            output.attach(NativeDubboBridge.growProviderResponse(responseHandle, 1), responseHandle);
            int length = writeBusinessExceptionResponse(output, businessFailure);
            NativeDubboBridge.completeProviderResponse(responseHandle, length);
        } catch (RuntimeException encodingFailure) {
            NativeDubboBridge.failProviderResponse(responseHandle,
                    "Failed to encode provider business exception: "
                            + providerFailureMessage(encodingFailure));
        } finally {
            releaseAsyncOutput(output);
        }
    }

    protected static String providerFailureMessage(Throwable failure) {
        Throwable current = unwrapCompletionFailure(failure);
        String message = current.getMessage();
        String rendered = message == null || message.isBlank()
                ? current.getClass().getName()
                : current.getClass().getName() + ": " + message;
        if (rendered.length() <= MAX_PROVIDER_FAILURE_MESSAGE_CHARS) {
            return rendered;
        }
        int end = MAX_PROVIDER_FAILURE_MESSAGE_CHARS;
        if (Character.isHighSurrogate(rendered.charAt(end - 1))) {
            end--;
        }
        return rendered.substring(0, end);
    }

    private static Throwable unwrapCompletionFailure(Throwable failure) {
        Throwable current = failure;
        for (int depth = 0; depth < 8; depth++) {
            if (!(current instanceof java.util.concurrent.CompletionException)
                    && !(current instanceof java.util.concurrent.ExecutionException)) {
                break;
            }
            Throwable cause = current.getCause();
            if (cause == null || cause == current) {
                break;
            }
            current = cause;
        }
        return current;
    }

    private static final class CodecContext {
        private final Hessian2Input input = new Hessian2Input();
        private final Hessian2Output output = new Hessian2Output();
    }

    private static final class AsyncOutputHolder {
        private final Hessian2Output output = new Hessian2Output();
        private boolean inUse;
    }
}
