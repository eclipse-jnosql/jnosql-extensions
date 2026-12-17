/*
 * Copyright (c) 2024,2026 Contributors to the Eclipse Foundation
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
 *  Ondro Mihalyi
 *  Renat R. Safiullin
 */
package org.eclipse.jnosql.jakartapersistence.communication;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Any;
import jakarta.enterprise.inject.Instance;
import jakarta.enterprise.inject.spi.CDI;
import jakarta.persistence.EntityManager;

import java.lang.annotation.Annotation;
import java.util.Optional;

/**
 *
 * @author Ondro Mihalyi
 */
@ApplicationScoped
public class EntityManagerProvider {

    public Optional<EntityManager> produceMatchingEntityManager(String persistenceUnit, Annotation[] qualifiers) {
        Optional<EntityManager> result = Optional.empty();
        boolean qualifiersPresent = qualifiers != null && qualifiers.length > 0;
        boolean persistenceUnitPresent = persistenceUnit != null && !persistenceUnit.isBlank();
        if (qualifiersPresent) {
            result = produceEntityManagerForQualifiers(qualifiers);
        }
        if (result.isEmpty() && persistenceUnitPresent) {
            result = produceEntityManagerForPersistenceUnit(persistenceUnit);
        }
        // Fall back to the default entity manager only when the repository doesn't request a specific one
        if (result.isEmpty() && !qualifiersPresent && !persistenceUnitPresent) {
            result = this.produceDefaultEntityManager();
        }
        return result;
    }

    protected Optional<EntityManager> produceEntityManagerForQualifiers(Annotation... qualifiers) {
        final Instance<EntityManager> emSelector = CDI.current().select(EntityManager.class, qualifiers);
        return emSelector.isResolvable() ? Optional.of(emSelector.get()) : Optional.empty();
    }

    protected Optional<EntityManager> produceEntityManagerForPersistenceUnit(String persistenceUnit) {
        for (EntityManager em : CDI.current().select(EntityManager.class, Any.Literal.INSTANCE)) {
            if (matchesPersistenceUnit(em.getEntityManagerFactory().getName(), persistenceUnit)) {
                return Optional.of(em);
            }
        }
        return Optional.empty();
    }

    /**
     * Compares the name reported by the {@code EntityManagerFactory} with the persistence unit name requested by
     * a repository. Some Jakarta EE servers report the JPA canonical name, which prefixes the persistence unit
     * name with the deployment name, e.g. {@code myapp.war#myPU} for persistence unit {@code myPU}.
     */
    private static boolean matchesPersistenceUnit(String entityManagerFactoryName, String persistenceUnit) {
        return entityManagerFactoryName.equals(persistenceUnit)
                || entityManagerFactoryName.endsWith("#" + persistenceUnit);
    }

    protected Optional<EntityManager> produceDefaultEntityManager() {
        return produceEntityManagerForQualifiers();
    }

}
