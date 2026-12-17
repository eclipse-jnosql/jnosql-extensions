/*
 * Copyright (c) 2026 Contributors to the Eclipse Foundation
 *
 *  All rights reserved. This program and the accompanying materials
 *  are made available under the terms of the Eclipse Public License 2.0
 *  and Apache License v2.0 which accompanies this distribution.
 *  The Eclipse Public License is available at https://www.eclipse.org/legal/epl-2.0
 *  and the Apache License v2.0 is available at https://www.apache.org/licenses/LICENSE-2.0
 *
 *  You may elect to redistribute this code under either of these licenses.
 *
 *  Contributors:
 *
 *  Renat R. Safiullin
 */
package org.eclipse.jnosql.jakartapersistence.mapping.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.se.SeContainer;
import jakarta.enterprise.inject.se.SeContainerInitializer;
import jakarta.enterprise.inject.spi.BeanManager;
import jakarta.transaction.Transactional;
import jakarta.transaction.Transactional.TxType;

import org.eclipse.jnosql.jakartapersistence.mapping.MethodScopedTransactionToken;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

/**
 * Tests {@link TransactionalTokenProxy}: which effective {@code jakarta.transaction.Transactional} attribute and
 * transaction state mean "the container will create a transaction scoped exactly to this repository method", and
 * how the token is scoped to the invocation.
 */
class TransactionalTokenProxyTest {

    private static SeContainer container;
    private static BeanManager beanManager;

    @BeforeAll
    static void initBeanManager() {
        container = SeContainerInitializer.newInstance().disableDiscovery()
                .addBeanClasses(BeanArchiveMarker.class)
                .initialize();
        beanManager = container.getBeanManager();
    }

    @AfterAll
    static void closeBeanManager() {
        container.close();
    }

    static class BeanArchiveMarker {
    }

    // Repository interfaces mimicking how applications annotate them

    @Transactional
    public interface InterfaceLevelRepository {
        String query();
    }

    public interface MethodLevelRepository {
        @Transactional(TxType.REQUIRES_NEW)
        String query();

        String other();
    }

    @Transactional
    public interface MixedLevelRepository {
        String query();

        @Transactional(TxType.MANDATORY)
        String mandatory();
    }

    public interface BaseTransactionalMethod {
        @Transactional
        String query();
    }

    public interface SubInterfaceRepository extends BaseTransactionalMethod {
        @Override
        String query(); // re-declared without annotations, the binding is still inherited
    }

    public interface PlainRepository {
        String query();
    }

    @Transactional(TxType.REQUIRES_NEW)
    public interface ThrowingRepository {
        String boom();
    }

    /** Records the token state at the delegation point, like {@code EnsureTransactionInterceptor} sees it. */
    private static class Recorder implements InvocationHandler {
        volatile Boolean tokenSeen;
        volatile boolean invoked;

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
            switch (method.getName()) {
                case "equals" -> {
                    return proxy == args[0];
                }
                case "hashCode" -> {
                    return System.identityHashCode(proxy);
                }
                case "toString" -> {
                    return "recorder";
                }
                default -> {
                }
            }
            invoked = true;
            tokenSeen = MethodScopedTransactionToken.isMethodScopedTransaction();
            if ("boom".equals(method.getName())) {
                throw new IllegalStateException("boom");
            }
            return "ok";
        }
    }

    private static <T> T wrap(Class<T> repositoryType, GlobalTransactionDetector detector, Recorder recorder) {
        T delegate = repositoryType.cast(Proxy.newProxyInstance(repositoryType.getClassLoader(),
                new Class[]{repositoryType}, recorder));
        TransactionalTokenProxy<T> tokenProxy =
                new TransactionalTokenProxy<>(delegate, repositoryType, beanManager, detector);
        return repositoryType.cast(Proxy.newProxyInstance(repositoryType.getClassLoader(),
                new Class[]{repositoryType}, tokenProxy));
    }

    private static GlobalTransactionDetector detector(Boolean active) {
        return () -> active;
    }

    @Test
    void requiredWithoutActiveTransactionIsMethodScoped() {
        Recorder recorder = new Recorder();
        wrap(InterfaceLevelRepository.class, detector(Boolean.FALSE), recorder).query();
        assertTrue(recorder.invoked);
        assertTrue(recorder.tokenSeen, "REQUIRED with no transaction in progress creates a method-scoped one");
    }

    @Test
    void requiredWithActiveTransactionKeepsLaziness() {
        Recorder recorder = new Recorder();
        wrap(InterfaceLevelRepository.class, detector(Boolean.TRUE), recorder).query();
        assertFalse(recorder.tokenSeen, "REQUIRED joins the caller transaction, which may outlive the method");
    }

    @Test
    void requiredInUnknownEnvironmentKeepsLaziness() {
        Recorder recorder = new Recorder();
        wrap(InterfaceLevelRepository.class, detector(null), recorder).query();
        assertFalse(recorder.tokenSeen, "without Jakarta Transactions the proxy must not claim a method-scoped one");
    }

    @Test
    void requiresNewIsAlwaysMethodScoped() {
        Recorder recorder = new Recorder();
        wrap(MethodLevelRepository.class, detector(Boolean.TRUE), recorder).query();
        assertTrue(recorder.tokenSeen, "REQUIRES_NEW commits when the method returns even with a caller transaction");
    }

    @Test
    void methodWithoutTransactionalIsDelegatedWithoutToken() {
        Recorder recorder = new Recorder();
        wrap(MethodLevelRepository.class, detector(Boolean.FALSE), recorder).other();
        assertTrue(recorder.invoked);
        assertFalse(recorder.tokenSeen);
    }

    @Test
    void methodLevelAttributeOverridesInterfaceLevel() {
        Recorder recorder = new Recorder();
        MixedLevelRepository repository = wrap(MixedLevelRepository.class, detector(Boolean.FALSE), recorder);

        repository.query();
        assertTrue(recorder.tokenSeen);

        recorder.tokenSeen = null;
        repository.mandatory();
        assertFalse(recorder.tokenSeen, "MANDATORY on the method overrides REQUIRED from the interface");
    }

    @Test
    void transactionalDeclaredOnSuperInterfaceMethodIsInherited() {
        Recorder recorder = new Recorder();
        wrap(SubInterfaceRepository.class, detector(Boolean.FALSE), recorder).query();
        assertTrue(recorder.tokenSeen);
    }

    // Note: a stereotype that composes @Transactional is resolved by the same CdiUtil machinery that
    // copyInterceptors uses to collect interceptor bindings for the container, so it works wherever the
    // interface-level @Transactional itself works. It cannot be asserted here: Weld's BeanManager.isStereotype()
    // returns false for annotations that are not part of a discovered bean archive, which a SE unit test is.

    @Test
    void plainRepositoryIsNotWrapped() {
        Recorder recorder = new Recorder();
        PlainRepository delegate = (PlainRepository) Proxy.newProxyInstance(PlainRepository.class.getClassLoader(),
                new Class[]{PlainRepository.class}, recorder);
        assertSame(delegate, TransactionalTokenProxy.createIfTransactional(delegate, beanManager,
                PlainRepository.class, detector(null)));
        assertFalse(recorder.invoked);
    }

    @Test
    void customDetectorBeanIsPreferredOverTheDefault() {
        try (SeContainer custom = SeContainerInitializer.newInstance().disableDiscovery()
                .addBeanClasses(CustomDetectorBean.class).initialize()) {
            CustomDetectorBean.calls = 0;
            Recorder recorder = new Recorder();
            InterfaceLevelRepository delegate = (InterfaceLevelRepository) Proxy.newProxyInstance(
                    InterfaceLevelRepository.class.getClassLoader(), new Class[]{InterfaceLevelRepository.class},
                    recorder);
            TransactionalTokenProxy.createIfTransactional(delegate, custom.getBeanManager(),
                    InterfaceLevelRepository.class, detector(Boolean.FALSE)).query();
            assertTrue(CustomDetectorBean.calls > 0, "a GlobalTransactionDetector bean replaces the default one");
            assertFalse(recorder.tokenSeen, "the bean reports an active transaction, so REQUIRED joins it");
        }
    }

    @ApplicationScoped
    public static class CustomDetectorBean implements GlobalTransactionDetector {
        static int calls;

        @Override
        public Boolean isGlobalTransactionActive() {
            calls++;
            return Boolean.TRUE;
        }
    }

    @Test
    void tokenIsRemovedAfterTheCall() {
        Recorder recorder = new Recorder();
        wrap(InterfaceLevelRepository.class, detector(Boolean.FALSE), recorder).query();
        assertTrue(recorder.tokenSeen, "visible during the call");
        assertFalse(MethodScopedTransactionToken.isMethodScopedTransaction(), "removed after the call");
    }

    @Test
    void tokenIsRestoredAfterDelegateException() {
        Recorder recorder = new Recorder();
        ThrowingRepository repository = wrap(ThrowingRepository.class, detector(Boolean.TRUE), recorder);
        IllegalStateException thrown = assertThrows(IllegalStateException.class, repository::boom);
        assertEquals("boom", thrown.getMessage(), "the delegate exception keeps its type, not UndeclaredThrowable");
        assertTrue(recorder.tokenSeen, "the token was set during the failed call");
        assertFalse(MethodScopedTransactionToken.isMethodScopedTransaction(), "the token is removed despite the exception");
    }

    @Test
    void innerCallRestoresTheOuterTokenValue() {
        // An outer frame (e.g. an enclosing repository call) already left the token set to true
        Boolean outer = MethodScopedTransactionToken.setMethodScopedTransaction(true);
        try {
            Recorder recorder = new Recorder();
            wrap(MixedLevelRepository.class, detector(Boolean.FALSE), recorder).mandatory();
            assertFalse(recorder.tokenSeen, "the inner call temporarily replaced the token");
            assertTrue(MethodScopedTransactionToken.isMethodScopedTransaction(), "the outer value is back");
        } finally {
            MethodScopedTransactionToken.restore(outer);
        }
        assertFalse(MethodScopedTransactionToken.isMethodScopedTransaction());
    }

}
