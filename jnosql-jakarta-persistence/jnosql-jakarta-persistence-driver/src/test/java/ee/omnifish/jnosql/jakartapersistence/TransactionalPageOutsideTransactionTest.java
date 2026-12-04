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
package ee.omnifish.jnosql.jakartapersistence;

import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertThrows;

import jakarta.data.page.Page;
import jakarta.data.page.PageRequest;
import jakarta.enterprise.inject.se.SeContainer;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityTransaction;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Set;

/**
 * A repository interface annotated with {@code jakarta.transaction.Transactional}: the container interceptor owns
 * the transaction, but that transaction ends with the repository method, so the returned {@link Page} must be
 * materialized like in the driver-owned-transaction case (GlassFish #25941). In Java SE the container's JTA
 * transaction cannot enlist the RESOURCE_LOCAL {@code EntityManager}; the test's local transaction stands in for
 * it, exactly as {@link GlobalTransactionDetector} reports it to the token proxy, and closing the entity manager
 * after the transaction stands in for a container closing the transaction-scoped one.
 */
public class TransactionalPageOutsideTransactionTest {

    private SeContainer cdiContainer;
    private EntityManager entityManager;
    private PagePersonRepository setupRepository;

    @BeforeEach
    void init() {
        TestJakartaPersistenceClassScanner.standardRepositories = Set.of(
                PagePersonRepository.class,
                InterfaceTransactionalPagePersonRepository.class,
                RequiresNewMethodPagePersonRepository.class);

        cdiContainer = TestSupport.cdiInitializerWithDefaultEmProducer()
                .initialize();

        entityManager = cdiContainer.select(EntityManager.class).get();
        setupRepository = cdiContainer.select(PagePersonRepository.class).get();

        setupRepository.deleteAllPersons();

        Person alice = new Person();
        alice.setName("Alice");
        alice.setAge(30);
        setupRepository.insert(alice);

        Person alicia = new Person();
        alicia.setName("Alicia");
        alicia.setAge(25);
        setupRepository.insert(alicia);
    }

    @AfterEach
    void cleanup() {
        cdiContainer.close();
    }

    @Test
    @DisplayName("Page from a @Transactional repository called without a caller transaction stays usable after the call")
    void pageMaterializedForMethodScopedTransaction() {
        InterfaceTransactionalPagePersonRepository repository =
                cdiContainer.select(InterfaceTransactionalPagePersonRepository.class).get();

        Page<Person> page = repository.findByNameLike("Ali%", PageRequest.ofPage(1).size(10));
        closeEntityManager();

        assertThat(page.content(), hasSize(2));
        assertThat(page.totalElements(), is(2L));
    }

    @Test
    @DisplayName("Page from a @Transactional repository joining a caller transaction stays lazy")
    void pageStaysLazyWhenJoiningCallerTransaction() {
        InterfaceTransactionalPagePersonRepository repository =
                cdiContainer.select(InterfaceTransactionalPagePersonRepository.class).get();

        EntityTransaction callerTransaction = entityManager.getTransaction();
        callerTransaction.begin();
        Page<Person> page;
        try {
            page = repository.findByNameLike("Ali%", PageRequest.ofPage(1).size(10));
            callerTransaction.commit();
        } finally {
            if (callerTransaction.isActive()) {
                callerTransaction.rollback();
            }
        }
        closeEntityManager();

        // Not preloaded, and not read yet inside the transaction either: after the transaction ended and the
        // EntityManager was closed, the lazy page fails, as it does in the container - the caller could still
        // have consumed it inside the transaction, which is the laziness OndroMih asked to preserve
        assertThrows(IllegalStateException.class, page::content);
    }

    @Test
    @DisplayName("Page from a @Transactional(REQUIRES_NEW) repository method is preloaded despite a caller transaction")
    void pageMaterializedForRequiresNewDespiteCallerTransaction() {
        RequiresNewMethodPagePersonRepository repository =
                cdiContainer.select(RequiresNewMethodPagePersonRepository.class).get();

        EntityTransaction callerTransaction = entityManager.getTransaction();
        callerTransaction.begin();
        Page<Person> page;
        try {
            page = repository.findByNameLike("Ali%", PageRequest.ofPage(1).size(10));
            callerTransaction.commit();
        } finally {
            if (callerTransaction.isActive()) {
                callerTransaction.rollback();
            }
        }
        closeEntityManager();

        // REQUIRES_NEW committed its own transaction when the method returned, and the page was loaded there
        assertThat(page.content(), hasSize(2));
        assertThat(page.totalElements(), is(2L));
    }

    // Stands in for a container-managed, transaction-scoped EntityManager, which is closed once the transaction ends
    private void closeEntityManager() {
        entityManager.close();
    }

}
