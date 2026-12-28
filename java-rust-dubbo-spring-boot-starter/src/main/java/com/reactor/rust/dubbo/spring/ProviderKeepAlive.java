package com.reactor.rust.dubbo.spring;

import java.util.concurrent.CountDownLatch;

/**
 * Keeps the JVM alive while the native Dubbo provider serves.
 *
 * <p>Native business workers attach to the JVM as daemon threads so a late callback can never
 * pin JVM exit. A provider-only application ({@code spring.main.web-application-type=none})
 * therefore has no non-daemon thread of its own; this parked thread plays the role Tomcat's
 * await thread plays for web applications and is released when the lifecycle stops.
 */
final class ProviderKeepAlive {
    static final String THREAD_NAME = "reactor-dubbo-provider-keepalive";

    private CountDownLatch release;
    private Thread thread;

    synchronized void start() {
        if (thread != null) {
            return;
        }
        CountDownLatch latch = new CountDownLatch(1);
        Thread keepAlive = new Thread(null, new KeepAliveTask(latch), THREAD_NAME, 64 * 1024L, false);
        keepAlive.setDaemon(false);
        keepAlive.start();
        release = latch;
        thread = keepAlive;
    }

    synchronized void stop() {
        if (thread == null) {
            return;
        }
        release.countDown();
        release = null;
        thread = null;
    }

    synchronized boolean isActive() {
        return thread != null && thread.isAlive();
    }

    private static final class KeepAliveTask implements Runnable {
        private final CountDownLatch latch;

        private KeepAliveTask(CountDownLatch latch) {
            this.latch = latch;
        }

        @Override
        public void run() {
            while (true) {
                try {
                    latch.await();
                    return;
                } catch (InterruptedException ignored) {
                    // Only the lifecycle releases the provider; stray interrupts do not end serving.
                }
            }
        }
    }
}
