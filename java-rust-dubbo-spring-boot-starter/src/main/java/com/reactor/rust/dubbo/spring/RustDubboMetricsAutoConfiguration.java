package com.reactor.rust.dubbo.spring;

import com.reactor.rust.dubbo.runtime.NativeDubboRuntime;
import io.micrometer.core.instrument.FunctionCounter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;
import java.util.function.ToDoubleFunction;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigureAfter;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;

/**
 * Exposes Rust Dubbo native pool, queue, backpressure, admission, and JNI guard counters
 * to Micrometer / Prometheus via a scrape-cached single-JNI-call snapshot.
 */
@AutoConfiguration
@AutoConfigureAfter(RustDubboAutoConfiguration.class)
@ConditionalOnClass({MeterRegistry.class, MeterBinder.class})
@ConditionalOnBean(NativeDubboRuntime.class)
@ConditionalOnProperty(prefix = "reactor.dubbo", name = "enabled", matchIfMissing = true)
public class RustDubboMetricsAutoConfiguration {

    @Bean("rustDubboNativeMeterBinder")
    @ConditionalOnMissingBean(name = "rustDubboNativeMeterBinder")
    MeterBinder rustDubboNativeMeterBinder(NativeDubboRuntime runtime) {
        return new NativeDubboMeterBinder(new RuntimeMetricsSupplier(runtime), 1_000_000_000L);
    }

    private static final class RuntimeMetricsSupplier implements Supplier<String> {
        private final NativeDubboRuntime runtime;

        private RuntimeMetricsSupplier(NativeDubboRuntime runtime) {
            this.runtime = runtime;
        }

        @Override
        public String get() {
            return runtime.metricsJson();
        }
    }

    static final class NativeDubboMeterBinder implements MeterBinder {

        private static final String[][] GAUGES = {
            {"clients", "reactor.dubbo.native.clients", "Active native Dubbo clients"},
            {"clientConnections", "reactor.dubbo.native.client.connections", "Configured native Dubbo client connections"},
            {"clientInFlight", "reactor.dubbo.native.client.in_flight", "In-flight native Dubbo client requests"},
            {"clientConnected", "reactor.dubbo.native.client.connected", "Connected native Dubbo client transports"},
            {"clientQueuedCommands", "reactor.dubbo.native.client.queued_commands", "Queued native Dubbo client commands"},
            {"clientPendingResponses", "reactor.dubbo.native.client.pending_responses", "Pending native Dubbo client responses"},
            {"providers", "reactor.dubbo.native.providers", "Active native Dubbo providers"},
            {"providerLanes", "reactor.dubbo.native.provider.lanes", "Configured native Dubbo provider lanes"},
            {"providerActiveConnections", "reactor.dubbo.native.provider.active_connections", "Active provider TCP connections"},
            {"providerInFlight", "reactor.dubbo.native.provider.in_flight", "In-flight provider invocations"},
            {"providerLaneActive", "reactor.dubbo.native.provider.lane_active", "Active provider lane executions"},
            {"providerPendingResponses", "reactor.dubbo.native.provider.pending_responses", "Pending provider responses"},
            {"providerOutputHandles", "reactor.dubbo.native.provider.output_handles", "Live native provider output handles"},
            {"providerOutputBytes", "reactor.dubbo.native.provider.output_bytes", "Retained native provider output bytes"},
            {"nativeResponseHandles", "reactor.dubbo.native.response.handles", "Live native response handles"},
            {"nativeResponseBytes", "reactor.dubbo.native.response.bytes", "Retained native response bytes"},
            {"providerWireBytesUsed", "reactor.dubbo.native.provider.wire_bytes_used", "In-flight provider wire bytes"},
            {"providerWireBytesLimit", "reactor.dubbo.native.provider.wire_bytes_limit", "Configured provider wire byte limit"},
            {"providerConnectionAdmissionUsed", "reactor.dubbo.native.provider.connection_admission_used", "Admitted provider connections"},
            {"providerResponseAdmissionUsed", "reactor.dubbo.native.provider.response_admission_used", "Admitted provider responses"}
        };

        private static final String[][] COUNTERS = {
            {"clientInvocations", "reactor.dubbo.native.client.invocations", "Total native Dubbo client invocations"},
            {"clientCompleted", "reactor.dubbo.native.client.completed", "Total completed native Dubbo client invocations"},
            {"clientFailed", "reactor.dubbo.native.client.failed", "Total failed native Dubbo client invocations"},
            {"clientPermitTimeouts", "reactor.dubbo.native.client.permit_timeouts", "Client concurrency permit timeouts"},
            {"clientQueueTimeouts", "reactor.dubbo.native.client.queue_timeouts", "Client command queue timeouts"},
            {"clientResponseTimeouts", "reactor.dubbo.native.client.response_timeouts", "Client response timeouts"},
            {"clientLateResponses", "reactor.dubbo.native.client.late_responses", "Late client responses discarded"},
            {"providerAccepted", "reactor.dubbo.native.provider.accepted", "Total accepted provider invocations"},
            {"providerRejected", "reactor.dubbo.native.provider.rejected", "Total rejected provider invocations"},
            {"providerLaneRejected", "reactor.dubbo.native.provider.lane_rejected", "Total provider lane rejections"},
            {"providerCompleted", "reactor.dubbo.native.provider.completed", "Total completed provider invocations"},
            {"providerFailed", "reactor.dubbo.native.provider.failed", "Total failed provider invocations"},
            {"providerAcceptErrors", "reactor.dubbo.native.provider.accept_errors", "Total provider socket accept errors"},
            {"nativeResponseAdmissionRejections", "reactor.dubbo.native.response.admission_rejections", "Response admission rejections"},
            {"providerWireRejections", "reactor.dubbo.native.provider.wire_rejections", "Provider wire budget rejections"},
            {"asyncCallbackCompleted", "reactor.dubbo.native.async_callback.completed", "Completed native async callbacks"},
            {"asyncCallbackFailed", "reactor.dubbo.native.async_callback.failed", "Failed native async callbacks"},
            {"asyncCallbackRejected", "reactor.dubbo.native.async_callback.rejected", "Rejected native async callbacks"},
            {"jniPanicsCaught", "reactor.dubbo.native.jni.panics_caught", "Panics caught at Rust Dubbo JNI boundary"},
            {"jniInvalidArgs", "reactor.dubbo.native.jni.invalid_args", "Invalid arguments rejected at Rust Dubbo JNI boundary"},
            {"jniExceptionsThrown", "reactor.dubbo.native.jni.exceptions_thrown", "Java exceptions thrown from Rust Dubbo JNI boundary"}
        };

        private final Supplier<String> metricsJsonSupplier;
        private final long cacheTtlNanos;
        private volatile Map<String, Long> cached = Map.of();
        private volatile long cachedAtNanos;

        NativeDubboMeterBinder(Supplier<String> metricsJsonSupplier, long cacheTtlNanos) {
            this.metricsJsonSupplier = metricsJsonSupplier;
            this.cacheTtlNanos = cacheTtlNanos;
        }

        @Override
        public void bindTo(MeterRegistry registry) {
            for (String[] def : GAUGES) {
                Gauge.builder(def[1], this, new MetricReader(def[0]))
                        .description(def[2])
                        .register(registry);
            }
            for (String[] def : COUNTERS) {
                FunctionCounter.builder(def[1], this, new MetricReader(def[0]))
                        .description(def[2])
                        .register(registry);
            }
        }

        private static final class MetricReader implements ToDoubleFunction<NativeDubboMeterBinder> {
            private final String key;

            private MetricReader(String key) {
                this.key = key;
            }

            @Override
            public double applyAsDouble(NativeDubboMeterBinder binder) {
                return binder.readMetric(key);
            }
        }

        double readMetric(String key) {
            Map<String, Long> snapshot = snapshot();
            Long value = snapshot.get(key);
            return value == null ? 0.0d : value.doubleValue();
        }

        private Map<String, Long> snapshot() {
            long now = System.nanoTime();
            Map<String, Long> current = cached;
            if (current != null && !current.isEmpty() && (now - cachedAtNanos) < cacheTtlNanos) {
                return current;
            }
            synchronized (this) {
                now = System.nanoTime();
                if (cached != null && !cached.isEmpty() && (now - cachedAtNanos) < cacheTtlNanos) {
                    return cached;
                }
                Map<String, Long> parsed = parseFlatLongJson(safeMetricsJson());
                cached = parsed;
                cachedAtNanos = now;
                return parsed;
            }
        }

        private String safeMetricsJson() {
            try {
                String raw = metricsJsonSupplier.get();
                return raw == null ? "{}" : raw;
            } catch (RuntimeException | LinkageError ignored) {
                return "{}";
            }
        }

        static Map<String, Long> parseFlatLongJson(String json) {
            Map<String, Long> out = new HashMap<>(64);
            if (json == null || json.length() < 2) {
                return out;
            }
            int len = json.length();
            int i = 0;
            while (i < len) {
                int keyStart = json.indexOf('"', i);
                if (keyStart < 0) break;
                int keyEnd = json.indexOf('"', keyStart + 1);
                if (keyEnd < 0) break;
                int colon = json.indexOf(':', keyEnd + 1);
                if (colon < 0) break;
                int valStart = colon + 1;
                while (valStart < len && json.charAt(valStart) <= ' ') valStart++;
                if (valStart >= len) break;
                char first = json.charAt(valStart);
                if (first == '"') {
                    int strEnd = json.indexOf('"', valStart + 1);
                    if (strEnd < 0) break;
                    i = strEnd + 1;
                    continue;
                }
                int valEnd = valStart;
                if (first == '-') valEnd++;
                while (valEnd < len && json.charAt(valEnd) >= '0' && json.charAt(valEnd) <= '9') {
                    valEnd++;
                }
                if (valEnd > valStart && !(valEnd == valStart + 1 && first == '-')) {
                    try {
                        out.put(json.substring(keyStart + 1, keyEnd),
                                Long.parseLong(json, valStart, valEnd, 10));
                    } catch (NumberFormatException ignored) {
                        // Skip non-long values
                    }
                }
                i = valEnd + 1;
            }
            return out;
        }
    }
}
