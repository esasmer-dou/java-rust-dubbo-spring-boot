package com.reactor.rust.dubbo.runtime;

/** Explicit wire-to-JSON scalar contract. No reflective or dynamic codec selection. */
public enum NativeJsonScalar {
    BOOLEAN(1), INT(2), LONG(3), STRING(4);

    final int wireId;

    NativeJsonScalar(int wireId) {
        this.wireId = wireId;
    }
}
