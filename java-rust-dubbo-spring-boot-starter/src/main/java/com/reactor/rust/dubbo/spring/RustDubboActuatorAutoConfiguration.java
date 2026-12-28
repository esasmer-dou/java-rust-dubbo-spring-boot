package com.reactor.rust.dubbo.spring;

import com.reactor.rust.dubbo.runtime.NativeDubboRuntime;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigureAfter;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;

@AutoConfiguration
@AutoConfigureAfter(RustDubboAutoConfiguration.class)
@ConditionalOnClass(HealthIndicator.class)
@ConditionalOnBean(NativeDubboRuntime.class)
@ConditionalOnProperty(prefix = "reactor.dubbo", name = "enabled", matchIfMissing = true)
public class RustDubboActuatorAutoConfiguration {
    @Bean("rustDubboHealthIndicator")
    @ConditionalOnMissingBean(name = "rustDubboHealthIndicator")
    HealthIndicator rustDubboHealthIndicator(NativeDubboRuntime runtime,
                                              RustDubboProperties properties) {
        return new RustDubboHealthIndicator(runtime, properties);
    }

    private static final class RustDubboHealthIndicator implements HealthIndicator {
        private final NativeDubboRuntime runtime;
        private final RustDubboProperties properties;

        private RustDubboHealthIndicator(NativeDubboRuntime runtime, RustDubboProperties properties) {
            this.runtime = runtime;
            this.properties = properties;
        }

        @Override
        public Health health() {
            try {
                boolean clientsReady = runtime.clientsReady();
                boolean providerReady = !properties.getProvider().isEnabled()
                        || runtime.providerRunning();
                Health.Builder health = clientsReady && providerReady ? Health.up() : Health.down();
                return health
                        .withDetail("profile", properties.getProfile())
                        .withDetail("clientsReady", clientsReady)
                        .withDetail("unreadyClients", runtime.unreadyClients())
                        .withDetail("providerReady", providerReady)
                        .withDetail("nativeMetrics", runtime.metricsJson())
                        .build();
            } catch (RuntimeException error) {
                return Health.down(error).build();
            }
        }
    }
}
