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

/**
 * Reports whether a global (Jakarta Transactions) transaction is active on the calling thread.
 * <p>
 * Used by {@link TransactionalTokenProxy} to tell a {@code jakarta.transaction.Transactional} interceptor call
 * that will create its own transaction (scoped to the repository method) from one that just joins a transaction
 * already owned by the caller (which may outlive the repository method). The default implementation,
 * {@link EntityManagerTransactionDetector}, asks the repository's {@code EntityManager}. A CDI bean implementing
 * this interface can be added to the application to replace it - the proxy selects the bean through the
 * {@code BeanManager} - which also allows tests to simulate an application server transaction coordinator.
 */
@FunctionalInterface
public interface GlobalTransactionDetector {

    /**
     * @return {@link Boolean#TRUE} if a global transaction is active on the calling thread,
     * {@link Boolean#FALSE} if global transactions are available but none is active on the calling thread,
     * or {@code null} if the environment does not expose global transactions at all
     */
    Boolean isGlobalTransactionActive();

}
