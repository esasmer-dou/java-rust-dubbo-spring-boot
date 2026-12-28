package com.reactor.rust.dubbo.spring;

import com.reactor.rust.dubbo.runtime.DubboClientRegistry;
import com.reactor.rust.dubbo.runtime.GeneratedDubboInjectionTarget;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.BeanPostProcessor;

final class DubboInjectionBeanPostProcessor implements BeanPostProcessor {
    private final ObjectProvider<GeneratedModuleCoordinator> coordinatorProvider;
    private final ObjectProvider<DubboClientRegistry> clientsProvider;
    private GeneratedModuleCoordinator coordinator;
    private DubboClientRegistry clients;

    DubboInjectionBeanPostProcessor(ObjectProvider<GeneratedModuleCoordinator> coordinatorProvider,
                                    ObjectProvider<DubboClientRegistry> clientsProvider) {
        this.coordinatorProvider = coordinatorProvider;
        this.clientsProvider = clientsProvider;
    }

    @Override
    public Object postProcessBeforeInitialization(Object bean, String beanName) throws BeansException {
        if (bean instanceof GeneratedDubboInjectionTarget target) {
            GeneratedModuleCoordinator resolvedCoordinator = this.coordinator;
            if (resolvedCoordinator == null) {
                resolvedCoordinator = coordinatorProvider.getObject();
                this.coordinator = resolvedCoordinator;
            }
            DubboClientRegistry resolvedClients = this.clients;
            if (resolvedClients == null) {
                resolvedClients = clientsProvider.getObject();
                this.clients = resolvedClients;
            }
            resolvedCoordinator.ensureClients();
            target.__rustDubboInject(resolvedClients);
        }
        return bean;
    }
}
