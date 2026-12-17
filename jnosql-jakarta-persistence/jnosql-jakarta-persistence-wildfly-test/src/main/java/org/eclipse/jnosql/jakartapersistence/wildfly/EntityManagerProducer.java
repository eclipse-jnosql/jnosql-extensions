/*
 *  Copyright (c) 2026 Contributors to the Eclipse Foundation
 *   All rights reserved. This program and the accompanying materials
 *   are made available under the terms of the Eclipse Public License 2.0
 *   and Apache License v2.0 which accompanies this distribution.
 *   The Eclipse Public License is available at https://www.eclipse.org/legal/epl-2.0
 *   and the Apache License v2.0 is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 *   You may elect to redistribute this code under either of these licenses.
 */
package org.eclipse.jnosql.jakartapersistence.wildfly;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

/**
 * Makes the {@code wfItems} transaction-scoped persistence context available to the JNoSQL Jakarta Persistence
 * driver, which selects the {@code EntityManager} CDI bean whose persistence unit matches the repository's
 * {@code @Repository(dataStore = ...)} attribute. GlassFish ships such producers as part of its JNoSQL
 * integration; an application on other Jakarta EE servers provides one itself.
 */
@ApplicationScoped
public class EntityManagerProducer {

    @PersistenceContext(unitName = "wfItems")
    private EntityManager entityManager;

    @Produces
    public EntityManager entityManager() {
        return entityManager;
    }
}
