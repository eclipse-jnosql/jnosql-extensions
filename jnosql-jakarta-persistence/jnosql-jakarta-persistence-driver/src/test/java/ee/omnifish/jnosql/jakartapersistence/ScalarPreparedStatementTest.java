/*
 * Copyright (c) 2026 Contributors to the Eclipse Foundation
 *  All rights reserved. This program and the accompanying materials
 *  are made available under the terms of the Eclipse Public License v1.0
 *  and Apache License v2.0 which accompanies this distribution.
 *  The Eclipse Public License is available at http://www.eclipse.org/legal/epl-v10.html
 *  and the Apache License v2.0 is available at http://www.opensource.org/licenses/Apache-2.0.
 *
 *  You may elect to redistribute this code under either of these licenses.
 */
package ee.omnifish.jnosql.jakartapersistence;

import jakarta.enterprise.inject.se.SeContainer;
import jakarta.persistence.EntityManager;

import java.util.List;
import java.util.Set;

import org.eclipse.jnosql.jakartapersistence.communication.PersistenceDatabaseManagerProvider;
import org.eclipse.jnosql.jakartapersistence.mapping.PersistenceDocumentTemplate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.is;

/**
 * Textual queries are executed by the persistence provider, so these tests document which scalar
 * operations and calculated updates EclipseLink on Derby understands in the direct JPQL path.
 */
public class ScalarPreparedStatementTest {
    private SeContainer cdiContainer;
    private PersistenceDocumentTemplate template;

    @BeforeEach
    void init() {
        TestJakartaPersistenceClassScanner.standardRepositories = Set.of(PersonRepository.class);
        cdiContainer = TestSupport.cdiInitializerWithDefaultEmProducer().initialize();
        template = new PersistenceDocumentTemplate(cdiContainer.select(PersistenceDatabaseManagerProvider.class).get()
                .getManager(em()));
        em().getTransaction().begin();
        em().createQuery("delete from ScalarItem r").executeUpdate();
        em().persist(new ScalarItem(1).stock(5, 10).money("10.00", "1.00", 100).names("Ada", "Lovelace").code("ABC_1"));
        em().persist(new ScalarItem(2).stock(10, 10).money("20.00", "2.00", 60).names("Smith", "Smith").code("ABCD1"));
        em().persist(new ScalarItem(3).stock(20, 10).money("5.00", "0.50", 10).names("Grace", null).code("50%off"));
        em().persist(new ScalarItem(4).stock(0, 3).money("100.00", "10.00", 20).names("Linus", "Torvalds").code("ABC!_9"));
        em().flush();
    }

    @AfterEach
    void cleanup() {
        em().getTransaction().commit();
        cdiContainer.close();
    }

    private EntityManager em() {
        return cdiContainer.select(EntityManager.class).get();
    }


    private List<Long> ids(String where, Object... namedValues) {
        var statement = template.prepare("SELECT r FROM ScalarItem r WHERE " + where, "ScalarItem");
        for (int i = 0; i < namedValues.length; i += 2) {
            statement.bind((String) namedValues[i], namedValues[i + 1]);
        }
        return statement.<ScalarItem>result().map(ScalarItem::getId).toList();
    }

    private void update(String set, String where, Object... namedValues) {
        var statement = template.prepare("UPDATE ScalarItem r SET " + set + " WHERE " + where, "ScalarItem");
        for (int i = 0; i < namedValues.length; i += 2) {
            statement.bind((String) namedValues[i], namedValues[i + 1]);
        }
        statement.result().toList();
        em().clear();
    }

    private ScalarItem find(long id) {
        return em().find(ScalarItem.class, id);
    }

    @Test
    void attributeComparison() {
        assertThat(ids("r.stock < r.minimumStock"), containsInAnyOrder(1L, 4L));
        assertThat(ids("r.firstName = r.lastName"), containsInAnyOrder(2L));
    }

    @Test
    void arithmeticWithParameters() {
        assertThat(ids("r.price * r.quantity > :limit", "limit", new java.math.BigDecimal("1100")),
                containsInAnyOrder(2L, 4L));
        assertThat(ids("r.price * (:extra + 1) > 100", "extra", 1), containsInAnyOrder(4L));
        assertThat(ids("(r.price + r.tax) * r.quantity > 1000"), containsInAnyOrder(1L, 2L, 4L));
        assertThat(ids("ABS(r.stock - r.minimumStock) >= 10"), containsInAnyOrder(3L));
        assertThat(ids("-r.stock = -20"), containsInAnyOrder(3L));
        assertThat(ids("r.stock / 3 = 1"), containsInAnyOrder(1L));
    }

    @Test
    void concatenation() {
        assertThat(ids("CONCAT(CONCAT(r.firstName, ' '), r.lastName) = :name", "name", "Ada Lovelace"),
                containsInAnyOrder(1L));
        assertThat(ids("UPPER(CONCAT(r.firstName, r.lastName)) = :name", "name", "GRACE"), is(empty()));
    }

    @Test
    void likeEscape() {
        assertThat(ids("r.code LIKE 'ABC!_%' ESCAPE '!'"), containsInAnyOrder(1L));
        assertThat(ids("r.code NOT LIKE 'ABC!_%' ESCAPE '!'"), containsInAnyOrder(2L, 3L, 4L));
        assertThat(ids("r.code LIKE :pattern ESCAPE '!'", "pattern", "%0!%%"), containsInAnyOrder(3L));
    }

    @Test
    void parametersCanBeRebound() {
        var statement = template.prepare("SELECT r FROM ScalarItem r WHERE r.stock + :delta > r.minimumStock",
                "ScalarItem");
        statement.bind("delta", 1);
        assertThat(statement.<ScalarItem>result().map(ScalarItem::getId).toList(), containsInAnyOrder(2L, 3L));
        statement.bind("delta", 6);
        assertThat(statement.<ScalarItem>result().map(ScalarItem::getId).toList(), containsInAnyOrder(1L, 2L, 3L, 4L));
    }

    @Test
    void countUsesTheSameExpression() {
        var statement = template.prepare("SELECT COUNT(r) FROM ScalarItem r WHERE r.price * r.quantity > :limit",
                "ScalarItem");
        statement.bind("limit", new java.math.BigDecimal("1100"));
        assertThat(statement.count(), is(2L));
    }

    @Test
    void calculatedUpdateWithArithmetic() {
        update("r.stock = r.stock - 1", "r.id = :id", "id", 3L);
        assertThat(find(3).getStock(), is(19L));
        assertThat(find(2).getStock(), is(10L));
        assertThat(find(3).getMinimumStock(), is(10L));
    }

    @Test
    void calculatedUpdateWithParameter() {
        update("r.stock = r.stock + :amount", "r.id = :id", "amount", 7L, "id", 1L);
        assertThat(find(1).getStock(), is(12L));
        assertThat(find(4).getStock(), is(0L));
    }

    @Test
    void updateWithAttributeReference() {
        update("r.stock = r.minimumStock", "r.id = :id", "id", 1L);
        assertThat(find(1).getStock(), is(10L));
        assertThat(find(4).getStock(), is(0L));
    }

    @Test
    void updateWithFunction() {
        update("r.firstName = UPPER(r.firstName)", "r.stock >= 0");
        assertThat(find(1).getFirstName(), is("ADA"));
        assertThat(find(4).getFirstName(), is("LINUS"));
        assertThat(find(1).getLastName(), is("Lovelace"));
    }

    @Test
    void updateWithConcatenation() {
        update("r.fullName = CONCAT(CONCAT(r.firstName, ' '), r.lastName)", "r.id = :id", "id", 1L);
        assertThat(find(1).getFullName(), is("Ada Lovelace"));
        assertThat(find(2).getFullName(), is((String) null));
    }

    @Test
    void multipleAssignmentsReadTheValuesBeforeTheUpdate() {
        update("r.stock = r.stock - 1, r.previousStock = r.stock", "r.id = :id", "id", 3L);
        assertThat(find(3).getStock(), is(19L));
        assertThat(find(3).getPreviousStock(), is(20L));
        assertThat(find(1).getPreviousStock(), is(0L));
    }

    @Test
    void updateParametersAreReboundOnEachExecution() {
        var statement = template.prepare("UPDATE ScalarItem r SET r.stock = r.stock + :amount WHERE r.id = :id",
                "ScalarItem");
        statement.bind("id", 2L).bind("amount", 1L);
        statement.result().toList();
        statement.bind("amount", 5L);
        statement.result().toList();
        em().clear();
        assertThat(find(2).getStock(), is(16L));
    }
}
