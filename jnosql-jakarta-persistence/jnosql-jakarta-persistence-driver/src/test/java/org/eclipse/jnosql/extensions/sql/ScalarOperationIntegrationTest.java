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
 *  Otavio Santana
 */
package org.eclipse.jnosql.extensions.sql;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.Persistence;
import org.eclipse.jnosql.extensions.sql.model.ScalarItem;
import org.eclipse.jnosql.mapping.PreparedStatement;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Runs the scalar operations (attribute comparisons, arithmetic, concatenation, LIKE ESCAPE and calculated
 * assignments) through real Jakarta Persistence Criteria queries (EclipseLink on Derby).
 */
class ScalarOperationIntegrationTest {

    private static EntityManagerFactory factory;

    private EntityManager entityManager;

    private SqlTemplate template;

    @BeforeAll
    static void createFactory() {
        factory = Persistence.createEntityManagerFactory("testPersistenceUnit");
    }

    @AfterAll
    static void closeFactory() {
        factory.close();
    }

    @BeforeEach
    void setUp() {
        this.entityManager = factory.createEntityManager();
        this.template = DefaultSqlTemplate.of(entityManager);
        this.template.deleteAll(ScalarItem.class);

        ScalarItem ann = ScalarItem.of(1);
        ann.firstName = "Ann";
        ann.lastName = "Ann";
        ann.name = "ANN ANN";
        ann.code = "ABC_1";
        ann.stock = 5;
        ann.minimumStock = 10;
        ann.previousStock = 0;
        ann.quantity = 200;
        ann.price = new BigDecimal("10.00");
        ann.tax = new BigDecimal("1.00");
        ann.income = 500;
        ann.expenses = 450;

        ScalarItem bob = ScalarItem.of(2);
        bob.firstName = "Bob";
        bob.lastName = "Lee";
        bob.name = "bob";
        bob.code = "ABCX1";
        bob.stock = 20;
        bob.minimumStock = 10;
        bob.previousStock = 0;
        bob.quantity = 50;
        bob.price = new BigDecimal("10.00");
        bob.tax = new BigDecimal("0.50");
        bob.income = 100;
        bob.expenses = 300;

        ScalarItem nobody = ScalarItem.of(3);
        nobody.lastName = "Zed";
        nobody.name = "zed";
        nobody.code = "50%";
        nobody.stock = 10;
        nobody.minimumStock = 10;
        nobody.previousStock = 0;
        nobody.quantity = 100;
        nobody.price = new BigDecimal("5.00");
        nobody.tax = new BigDecimal("0.20");
        nobody.income = 0;
        nobody.expenses = 0;

        this.template.insert(List.of(ann, bob, nobody));
        this.entityManager.clear();
    }

    private SqlPreparedStatement prepare(String query) {
        return (SqlPreparedStatement) template.prepare(query);
    }

    private List<Long> ids(String query, Object... parameters) {
        SqlPreparedStatement statement = prepare(query);
        for (int index = 0; index < parameters.length; index++) {
            statement.bind(index + 1, parameters[index]);
        }
        try (Stream<ScalarItem> stream = statement.result()) {
            return stream.map(item -> item.id).sorted().toList();
        }
    }

    private ScalarItem find(long id) {
        entityManager.clear();
        return template.<ScalarItem, Long>find(ScalarItem.class, id).orElseThrow();
    }

    private void update(String query, Object... parameters) {
        SqlPreparedStatement statement = prepare(query);
        for (int index = 0; index < parameters.length; index++) {
            statement.bind(index + 1, parameters[index]);
        }
        statement.result().close();
        entityManager.clear();
    }

    @Test
    @DisplayName("Should compare an attribute to another attribute, including mapped column names")
    void shouldCompareAttributes() {
        assertThat(ids("FROM ScalarItem WHERE stock < minimumStock")).containsExactly(1L);
        assertThat(ids("FROM ScalarItem WHERE stock = minimumStock")).containsExactly(3L);
        assertThat(ids("FROM ScalarItem WHERE stock >= minimumStock")).containsExactly(2L, 3L);
        assertThat(ids("FROM ScalarItem WHERE firstName = lastName")).containsExactly(1L);
    }

    @Test
    @DisplayName("Should evaluate arithmetic expressions in the database")
    void shouldEvaluateArithmetic() {
        assertThat(ids("FROM ScalarItem WHERE price * quantity > 1000")).containsExactly(1L);
        assertThat(ids("FROM ScalarItem WHERE (price + tax) * quantity > 1000")).containsExactly(1L);
        assertThat(ids("FROM ScalarItem WHERE ABS(income - expenses) > 100")).containsExactly(2L);
        assertThat(ids("FROM ScalarItem WHERE -stock < -15")).containsExactly(2L);
        assertThat(ids("FROM ScalarItem WHERE +stock = 10")).containsExactly(3L);
        assertThat(ids("FROM ScalarItem WHERE price * (?1 + 1) > 1000", 100)).containsExactly(1L, 2L);
    }

    @Test
    @DisplayName("Should keep integer division truncated and decimal division precise")
    void shouldDivide() {
        assertThat(ids("FROM ScalarItem WHERE stock / 3 = 1")).containsExactly(1L);
        assertThat(ids("FROM ScalarItem WHERE price / 4 > 2.4")).containsExactly(1L, 2L);
        assertThat(ids("FROM ScalarItem WHERE price / 4 > 1.2 AND price / 4 < 1.3")).containsExactly(3L);
    }

    @Test
    @DisplayName("Should surface division by zero from the database instead of evaluating in Java")
    void shouldFailDivisionByZero() {
        assertThatThrownBy(() -> ids("FROM ScalarItem WHERE stock / ?1 = 1", 0))
                .isInstanceOf(RuntimeException.class);
    }

    @Test
    @DisplayName("Should concatenate strings and propagate null operands")
    void shouldConcatenate() {
        assertThat(ids("FROM ScalarItem WHERE firstName || ' ' || lastName = ?1", "Bob Lee")).containsExactly(2L);
        assertThat(ids("FROM ScalarItem WHERE UPPER(firstName || lastName) = ?1", "BOBLEE")).containsExactly(2L);
        assertThat(ids("FROM ScalarItem WHERE UPPER(?1) = name", "ann ann")).containsExactly(1L);
        assertThat(ids("FROM ScalarItem WHERE firstName || lastName = 'Zed'")).isEmpty();
    }

    @Test
    @DisplayName("Should apply LIKE with ESCAPE and NOT LIKE")
    void shouldLikeWithEscape() {
        assertThat(ids("FROM ScalarItem WHERE code LIKE 'ABC!_%' ESCAPE '!'")).containsExactly(1L);
        assertThat(ids("FROM ScalarItem WHERE code LIKE '%50!%%' ESCAPE '!'")).containsExactly(3L);
        assertThat(ids("FROM ScalarItem WHERE code LIKE ?1 ESCAPE '!'", "ABC!_%")).containsExactly(1L);
        assertThat(ids("FROM ScalarItem WHERE code NOT LIKE 'ABC!_%' ESCAPE '!'")).containsExactly(2L, 3L);
        assertThat(ids("FROM ScalarItem WHERE code LIKE 'ABC_%'")).containsExactly(1L, 2L);
    }

    @Test
    @DisplayName("Should execute COUNT and DELETE with scalar predicates")
    void shouldCountAndDelete() {
        PreparedStatement count = prepare("SELECT COUNT(this) FROM ScalarItem WHERE stock < minimumStock");
        assertThat(count.<Long>singleResult().orElseThrow()).isEqualTo(1L);

        template.prepare("DELETE FROM ScalarItem WHERE price * quantity > 1000").result().close();
        entityManager.clear();
        assertThat(ids("FROM ScalarItem")).containsExactly(2L, 3L);
    }

    @Test
    @DisplayName("Should calculate numeric assignments in the database")
    void shouldUpdateNumbers() {
        update("UPDATE ScalarItem SET stock = stock - 1 WHERE id = ?1", 1L);
        assertThat(find(1).stock).isEqualTo(4);
        assertThat(find(2).stock).isEqualTo(20);

        update("UPDATE ScalarItem SET stock = minimumStock WHERE id = ?1", 1L);
        assertThat(find(1).stock).isEqualTo(10);
        assertThat(find(1).minimumStock).isEqualTo(10);

        update("UPDATE ScalarItem SET stock = ?1 + 10 WHERE id = ?2", 5, 2L);
        assertThat(find(2).stock).isEqualTo(15);
    }

    @Test
    @DisplayName("Should calculate string assignments in the database")
    void shouldUpdateStrings() {
        update("UPDATE ScalarItem SET name = UPPER(name) WHERE id = ?1", 2L);
        assertThat(find(2).name).isEqualTo("BOB");
        assertThat(find(3).name).isEqualTo("zed");

        update("UPDATE ScalarItem SET fullName = firstName || ' ' || lastName WHERE id = ?1", 2L);
        assertThat(find(2).fullName).isEqualTo("Bob Lee");

        update("UPDATE ScalarItem SET fullName = firstName || ' ' || lastName WHERE id = ?1", 3L);
        assertThat(find(3).fullName).isNull();
    }

    @Test
    @DisplayName("Should assign independently evaluated values and temporal values with calculated ones")
    void shouldUpdateEvaluatedAndMultiple() {
        LocalDateTime before = LocalDateTime.now().minusMinutes(1);
        update("UPDATE ScalarItem SET stock = stock - 1, updatedAt = LOCAL DATETIME WHERE id = ?1", 1L);
        ScalarItem item = find(1);
        assertThat(item.stock).isEqualTo(4);
        assertThat(item.updatedAt).isAfter(before);
        assertThat(find(2).updatedAt).isNull();
    }

    @Test
    @DisplayName("Should evaluate again with new parameters when a statement is executed repeatedly")
    void shouldRebind() {
        SqlPreparedStatement statement = prepare("UPDATE ScalarItem SET stock = stock + ?1 WHERE id = ?2");
        statement.bind(1, 5);
        statement.bind(2, 1L);
        statement.result().close();
        statement.bind(1, 7);
        statement.result().close();
        assertThat(find(1).stock).isEqualTo(17);

        SqlPreparedStatement filter = prepare("FROM ScalarItem WHERE price * (?1 + 1) > 1000");
        filter.bind(1, 100);
        try (Stream<ScalarItem> stream = filter.result()) {
            assertThat(stream.map(i -> i.id).sorted().toList()).containsExactly(1L, 2L);
        }
        filter.bind(1, 300);
        try (Stream<ScalarItem> stream = filter.result()) {
            assertThat(stream.map(i -> i.id).sorted().toList()).containsExactly(1L, 2L, 3L);
        }
    }

    @Test
    @DisplayName("Should reject an assignment that references another assignment before changing any data")
    void shouldRejectCrossAssignments() {
        assertThatThrownBy(() -> update(
                "UPDATE ScalarItem SET stock = stock - 1, previousStock = stock WHERE id = ?1", 1L))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThat(find(1).stock).isEqualTo(5);
        assertThat(find(1).previousStock).isZero();
    }

    @Test
    @DisplayName("Should reject an assignment of an incompatible type before changing any data")
    void shouldRejectIncompatibleAssignment() {
        assertThatThrownBy(() -> update("UPDATE ScalarItem SET stock = firstName || lastName WHERE id = ?1", 1L))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThat(find(1).stock).isEqualTo(5);
    }
}
