package com.reactor.rust.dubbo.runtime;

import java.util.HashMap;
import java.util.Map;

public final class DubboProviderRegistry implements NativeDubboDispatcher {
    private static final int DIRECT_INDEX_LIMIT = 256;

    private final Map<Integer, NativeDubboDispatcher> dispatchers = new HashMap<>();
    private final DubboProviderTelemetry telemetry;
    private volatile int singleServiceId;
    private volatile NativeDubboDispatcher singleDispatcher;
    private volatile NativeDubboDispatcher[] indexed;

    public DubboProviderRegistry() { this(DubboProviderTelemetry.NONE); }
    public DubboProviderRegistry(DubboProviderTelemetry telemetry) {
        this.telemetry = java.util.Objects.requireNonNull(telemetry, "telemetry");
    }
    public DubboProviderTelemetry telemetry() { return telemetry; }

    public void register(int serviceId, NativeDubboDispatcher dispatcher) {
        if (serviceId <= 0) {
            throw new IllegalArgumentException("serviceId must be positive");
        }
        if (dispatchers.putIfAbsent(serviceId, dispatcher) != null) {
            throw new IllegalStateException("Duplicate Dubbo service id " + serviceId);
        }
        if (dispatchers.size() == 1) {
            singleDispatcher = dispatcher;
            singleServiceId = serviceId;
        } else {
            singleServiceId = 0;
            singleDispatcher = null;
        }
        if (serviceId < DIRECT_INDEX_LIMIT) {
            NativeDubboDispatcher[] table = indexed;
            if (table == null || serviceId >= table.length) {
                int newLen = Math.min(DIRECT_INDEX_LIMIT, Math.max(16, Integer.highestOneBit(serviceId) << 1));
                table = table == null ? new NativeDubboDispatcher[newLen] : java.util.Arrays.copyOf(table, newLen);
            }
            table[serviceId] = dispatcher;
            indexed = table;
        }
    }

    public NativeDubboDispatcher dispatcher(int serviceId) {
        if (serviceId == singleServiceId && serviceId > 0) {
            NativeDubboDispatcher single = singleDispatcher;
            if (single != null) {
                return single;
            }
        }
        NativeDubboDispatcher[] table = indexed;
        if (table != null && serviceId > 0 && serviceId < table.length) {
            NativeDubboDispatcher found = table[serviceId];
            if (found != null) {
                return found;
            }
        }
        NativeDubboDispatcher dispatcher = dispatchers.get(serviceId);
        if (dispatcher == null) {
            throw new IllegalArgumentException("Unknown Dubbo service id " + serviceId);
        }
        return dispatcher;
    }

    public int size() {
        return dispatchers.size();
    }

    @Override
    public int dispatch(int serviceId, int methodId, java.nio.ByteBuffer request,
                        int requestLength, long responseHandle, java.nio.ByteBuffer response) {
        return dispatcher(serviceId).dispatch(serviceId, methodId, request, requestLength,
                responseHandle, response);
    }
}
