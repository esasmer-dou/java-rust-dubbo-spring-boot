package com.reactor.rust.dubbo.runtime;

import java.nio.ByteBuffer;

/** Immutable generated schema. No global registry or ClassLoader-retaining cache. */
public final class NativeJsonSchema {
    private final ByteBuffer program;

    public NativeJsonSchema(byte[] generatedProgram) {
        if (generatedProgram.length < 5 || generatedProgram.length > 8192) {
            throw new IllegalArgumentException("Native JSON schema must contain 5..8192 bytes");
        }
        program = ByteBuffer.allocateDirect(generatedProgram.length).put(generatedProgram).flip().asReadOnlyBuffer();
    }

    ByteBuffer program() { return program; }
}
