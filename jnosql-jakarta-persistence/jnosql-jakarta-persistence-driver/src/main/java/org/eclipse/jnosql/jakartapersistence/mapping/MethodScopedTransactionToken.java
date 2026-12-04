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
package org.eclipse.jnosql.jakartapersistence.mapping;

/**
 * A thread-bound flag set by the proxy installed by
 * {@code org.eclipse.jnosql.jakartapersistence.mapping.repository.TransactionalTokenProxy} when the repository
 * method about to be invoked will run in a Jakarta Transactions transaction that is scoped exactly to that
 * method: either no transaction exists and the {@code jakarta.transaction.Transactional} interceptor will create
 * one for the method call (a {@code REQUIRED} interceptor with no transaction in progress), or the interceptor
 * will suspend the existing one and create a new transaction committed when the method returns
 * ({@code REQUIRES_NEW}).
 * <p>
 * {@link EnsureTransactionInterceptor} reads the token to decide whether a lazily-loaded result such as
 * {@link jakarta.data.page.Page} has to be materialized before the method returns. This mirrors what it already
 * does when the driver creates the transaction itself: the transaction ends as the repository method returns, so
 * a lazy page would otherwise hit a closed {@code EntityManager} when read later.
 *
 * @see <a href="https://github.com/eclipse-ee4j/glassfish/issues/25941">GlassFish #25941</a>
 */
public final class MethodScopedTransactionToken {

    private static final ThreadLocal<Boolean> TOKEN = new ThreadLocal<>();

    private MethodScopedTransactionToken() {
    }

    /**
     * @return {@code true} if the repository method being invoked on the current thread will run in a transaction
     * that the {@code jakarta.transaction.Transactional} interceptor created only for that method
     */
    public static boolean isMethodScopedTransaction() {
        return Boolean.TRUE.equals(TOKEN.get());
    }

    /**
     * Sets the token for the current invocation.
     *
     * @param methodScoped whether the transaction to be created is scoped to the method about to be invoked
     * @return the previous token value, to be passed to {@link #restore(Boolean)}
     */
    public static Boolean setMethodScopedTransaction(boolean methodScoped) {
        Boolean previous = TOKEN.get();
        TOKEN.set(methodScoped);
        return previous;
    }

    /**
     * Restores the token value saved by {@link #setMethodScopedTransaction(boolean)}, removing the thread local
     * when the previous value was absent.
     *
     * @param previous the value returned by {@link #setMethodScopedTransaction(boolean)}
     */
    public static void restore(Boolean previous) {
        if (previous == null) {
            TOKEN.remove();
        } else {
            TOKEN.set(previous);
        }
    }

}
