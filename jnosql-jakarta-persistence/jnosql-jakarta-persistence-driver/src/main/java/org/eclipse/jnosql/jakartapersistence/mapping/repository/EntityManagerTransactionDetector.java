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

import jakarta.persistence.EntityManager;

/**
 * The default {@link GlobalTransactionDetector} of a repository: asks the repository's own
 * {@link EntityManager} whether it is joined to a transaction. In a Jakarta EE container a transaction-scoped
 * persistence context joins the global transaction in progress, so this reports the state the driver cares about
 * without any dependency that the Jakarta Persistence module would not have anyway.
 */
final class EntityManagerTransactionDetector implements GlobalTransactionDetector {

    private final EntityManager entityManager;

    EntityManagerTransactionDetector(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    @Override
    public Boolean isGlobalTransactionActive() {
        try {
            return entityManager.isJoinedToTransaction();
        } catch (RuntimeException notAvailable) {
            // An environment where the question cannot be answered; treat as possibly joined
            return null;
        }
    }

}
