/*
 * Copyright (c) 2026 Contributors to the Eclipse Foundation
 *
 *  All rights reserved. This program and the accompanying materials
 *  are made available under the terms of the Eclipse Public License 2.0
 *  and Apache License v2.0 which accompanies this distribution.
 *  The Eclipse Public License is available at https://www.eclipse.org/legal/epl-2.0
 *  and the Apache License v2.0 is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 *  You may elect to redistribute this code under either of these licenses.
 *
 *  Contributors:
 *
 *  Renat R. Safiullin
 */
package org.eclipse.jnosql.jakartapersistence.mapping.repository;

import jakarta.enterprise.inject.Instance;
import jakarta.enterprise.inject.spi.BeanManager;
import jakarta.transaction.Transactional;
import jakarta.transaction.Transactional.TxType;

import org.eclipse.jnosql.jakartapersistence.CdiUtil;
import org.eclipse.jnosql.jakartapersistence.mapping.MethodScopedTransactionToken;

import java.lang.annotation.Annotation;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * The outermost proxy of a produced repository instance. It is installed by
 * {@code CdiUtil.copyInterceptors} around the interceptor chain that the {@code BeanManager} creates for
 * {@code jakarta.transaction.Transactional} declared on a repository interface or its methods, so it sees the
 * invocation before the container's transaction interceptor runs.
 * <p>
 * For every intercepted call it resolves the effective {@code @Transactional} annotation (method level, inherited
 * from super-interfaces, overriding the interface level as required by the Interceptors specification) and, when
 * the {@code Transactional.TxType} means the container will create a transaction that ends with the method -
 * {@code REQUIRED} with no transaction in progress, or {@code REQUIRES_NEW} - it sets
 * {@link MethodScopedTransactionToken} for the duration of the call. {@code EnsureTransactionInterceptor} uses
 * the token to materialize lazily-loaded results such as {@link jakarta.data.page.Page} before that transaction
 * completes, exactly like it does when the driver owns the transaction.
 * <p>
 * When no effective {@code @Transactional} exists for any repository method, {@link #createIfTransactional}
 * returns the instance unwrapped, so repositories that do not use the annotation are not affected.
 *
 * @param <T> the repository interface type
 * @see <a href="https://github.com/eclipse-ee4j/glassfish/issues/25941">GlassFish #25941</a>
 */
public class TransactionalTokenProxy<T> implements InvocationHandler {

    private final T delegate;
    private final Class<T> type;
    private final GlobalTransactionDetector transactionDetector;
    private final Map<Method, Transactional> effectiveTransactional = new HashMap<>();

    public TransactionalTokenProxy(T delegate, Class<T> type, BeanManager beanManager,
            GlobalTransactionDetector transactionDetector) {
        this.delegate = delegate;
        this.type = type;
        this.transactionDetector = transactionDetector;
        initializeEffectiveTransactional(beanManager);
    }

    private void initializeEffectiveTransactional(BeanManager beanManager) {
        Transactional typeLevel = findTypeLevelTransactional(beanManager);
        for (Method method : type.getMethods()) {
            Transactional transactional = findTransactional(beanManager, method);
            if (transactional != null) {
                effectiveTransactional.put(method, transactional);
            } else if (typeLevel != null) {
                effectiveTransactional.put(method, typeLevel);
            }
        }
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
        Transactional transactional = effectiveTransactional.get(method);
        if (transactional == null) {
            return invokeDelegate(method, args);
        }
        Boolean previous = MethodScopedTransactionToken
                .setMethodScopedTransaction(isTransactionMethodScoped(transactional.value(), transactionDetector));
        try {
            return invokeDelegate(method, args);
        } finally {
            MethodScopedTransactionToken.restore(previous);
        }
    }

    private Object invokeDelegate(Method method, Object[] args) throws Throwable {
        try {
            return method.invoke(delegate, args);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }

    /**
     * Decides whether the {@code jakarta.transaction.Transactional} interceptor will create a transaction scoped
     * to the current repository method.
     *
     * @param txType the transaction attribute of the effective annotation
     * @param transactionDetector reports whether a global transaction is currently active
     * @return {@code true} when the transaction will exist only for the duration of the method call
     */
    static boolean isTransactionMethodScoped(TxType txType, GlobalTransactionDetector transactionDetector) {
        return switch (txType) {
            // REQUIRES_NEW always creates a new transaction committed at the method end
            case REQUIRES_NEW -> true;
            // REQUIRED creates a transaction only if none is active; that one commits at the method end.
            // If one is active, the caller owns it and laziness must be preserved.
            // An unknown environment (Java SE) is treated as if a caller-owned transaction might exist.
            case REQUIRED -> Boolean.FALSE.equals(transactionDetector.isGlobalTransactionActive());
            // MANDATORY, SUPPORTS: may join a caller-owned transaction outliving the method.
            // NOT_SUPPORTED, NEVER: the container creates no transaction for the method.
            default -> false;
        };
    }

    /**
     * Resolves the interceptor-spec effective {@code @Transactional} for a repository method: the annotation
     * declared on the method itself, on the method inherited through the interface hierarchy, {@code null} if
     * neither is present. (The interface-level fallback is applied by the caller.)
     */
    private static Transactional findTransactional(BeanManager beanManager, Method method) {
        Transactional declared = findTransactionalAmong(beanManager, method.getDeclaredAnnotations());
        if (declared != null) {
            return declared;
        }
        // A method re-declared in a sub-interface without annotations still inherits the bindings declared on
        // the super-interface method it overrides.
        Deque<Class<?>> toVisit = new ArrayDeque<>(superInterfacesOf(method.getDeclaringClass()));
        Set<Class<?>> visited = new HashSet<>();
        while (!toVisit.isEmpty()) {
            Class<?> iface = toVisit.poll();
            if (!visited.add(iface)) {
                continue;
            }
            Method inherited = matchingMethod(iface, method);
            if (inherited != null) {
                Transactional onSuperInterface = findTransactionalAmong(beanManager, inherited.getDeclaredAnnotations());
                if (onSuperInterface != null) {
                    return onSuperInterface;
                }
            }
            toVisit.addAll(superInterfacesOf(iface));
        }
        return null;
    }

    /**
     * Resolves {@code @Transactional} declared on the repository interface or inherited from its super-interfaces.
     */
    private Transactional findTypeLevelTransactional(BeanManager beanManager) {
        Deque<Class<?>> toVisit = new ArrayDeque<>();
        toVisit.add(type);
        Set<Class<?>> visited = new HashSet<>();
        while (!toVisit.isEmpty()) {
            Class<?> current = toVisit.poll();
            if (!visited.add(current)) {
                continue;
            }
            Transactional declared = findTransactionalAmong(beanManager, current.getDeclaredAnnotations());
            if (declared != null) {
                return declared;
            }
            toVisit.addAll(superInterfacesOf(current));
        }
        return null;
    }

    private static Transactional findTransactionalAmong(BeanManager beanManager, Annotation[] annotations) {
        for (Annotation annotation : CdiUtil.getAllInterceptorBindingsRecursively(beanManager, annotations)) {
            if (annotation.annotationType() == Transactional.class) {
                return (Transactional) annotation;
            }
        }
        return null;
    }

    private static Set<Class<?>> superInterfacesOf(Class<?> type) {
        Set<Class<?>> result = new HashSet<>();
        for (Class<?> iface : type.getInterfaces()) {
            result.add(iface);
        }
        return result;
    }

    private static Method matchingMethod(Class<?> iface, Method method) {
        try {
            return iface.getMethod(method.getName(), method.getParameterTypes());
        } catch (NoSuchMethodException e) {
            return null;
        }
    }

    /**
     * Wraps {@code delegate} only when some repository method or the interface itself declares
     * {@code jakarta.transaction.Transactional}; otherwise returns {@code delegate} unchanged.
     *
     * @param delegate the repository instance, possibly already wrapped by other proxies
     * @param beanManager the CDI bean manager
     * @param type the repository interface type
     * @param defaultDetector the detector to use unless the application provides a {@link GlobalTransactionDetector}
     *         CDI bean
     * @return the wrapped or unchanged instance
     */
    public static <T> T createIfTransactional(T delegate, BeanManager beanManager, Class<T> type,
            GlobalTransactionDetector defaultDetector) {
        Instance<GlobalTransactionDetector> detectorBean = beanManager.createInstance().select(GlobalTransactionDetector.class);
        if (detectorBean.isAmbiguous()) {
            throw new IllegalStateException("Multiple beans of type " + GlobalTransactionDetector.class.getName()
                    + " are available, exactly one custom detector can be provided");
        }
        GlobalTransactionDetector detector = detectorBean.isUnsatisfied()
                ? (defaultDetector == null ? () -> null : defaultDetector)
                : detectorBean.get();
        TransactionalTokenProxy<T> proxy = new TransactionalTokenProxy<>(delegate, type, beanManager, detector);
        if (proxy.effectiveTransactional.isEmpty()) {
            return delegate;
        }
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class[]{type}, proxy);
    }

}
