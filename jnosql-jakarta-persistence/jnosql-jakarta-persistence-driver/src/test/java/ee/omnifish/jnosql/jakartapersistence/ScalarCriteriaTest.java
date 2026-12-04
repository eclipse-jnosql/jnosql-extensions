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

import org.eclipse.jnosql.communication.Condition;
import org.eclipse.jnosql.communication.ReferenceToken;
import org.eclipse.jnosql.communication.Value;
import org.eclipse.jnosql.communication.function.FunctionArgument;
import org.eclipse.jnosql.communication.function.NativeFunction;
import org.eclipse.jnosql.communication.semistructured.CriteriaCondition;
import org.eclipse.jnosql.communication.semistructured.CriteriaOperand;
import org.eclipse.jnosql.communication.semistructured.DeleteQuery;
import org.eclipse.jnosql.communication.semistructured.Element;
import org.eclipse.jnosql.communication.semistructured.SelectQuery;
import org.eclipse.jnosql.jakartapersistence.communication.PersistenceDatabaseManagerProvider;
import org.eclipse.jnosql.jakartapersistence.mapping.PersistenceDocumentTemplate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.is;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Scalar operations in structured queries are translated to Criteria expressions and executed by
 * EclipseLink on Derby.
 */
public class ScalarCriteriaTest {

    private static final String ENTITY = "ScalarItem";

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

    private static FunctionArgument attr(String name) {
        return FunctionArgument.attribute(name);
    }

    private static FunctionArgument lit(Object value) {
        return FunctionArgument.literal(value);
    }

    private static FunctionArgument fn(String name, FunctionArgument... args) {
        return FunctionArgument.function(NativeFunction.of(name, args));
    }

    private static CriteriaOperand function(String name, FunctionArgument... args) {
        return new CriteriaOperand.Function(NativeFunction.of(name, args));
    }

    private static CriteriaOperand constant(Object value) {
        return new CriteriaOperand.Constant(Value.of(value));
    }

    private static CriteriaCondition compare(CriteriaOperand left, Condition condition, CriteriaOperand right) {
        return CriteriaCondition.of(left, condition, right);
    }

    private List<Long> ids(CriteriaCondition condition) {
        return template.<ScalarItem>select(SelectQuery.builder().from(ENTITY).where(condition).build())
                .map(ScalarItem::getId).toList();
    }

    @Test
    void attributeLessThanAttribute() {
        assertThat(ids(CriteriaCondition.lt(Element.of("stock", new ReferenceToken("minimumStock")))),
                containsInAnyOrder(1L, 4L));
    }

    @Test
    void attributeEqualsAttribute() {
        assertThat(ids(CriteriaCondition.eq(Element.of("firstName", new ReferenceToken("lastName")))),
                containsInAnyOrder(2L));
    }

    @Test
    void referenceIsNotALiteralString() {
        assertThat(ids(CriteriaCondition.eq(Element.of("firstName", "lastName"))), is(empty()));
    }

    @Test
    void attributeComparisonInsideBooleanGroup() {
        var cond = CriteriaCondition.and(CriteriaCondition.gte(Element.of("stock", new ReferenceToken("minimumStock"))),
                CriteriaCondition.gt("quantity", 50));
        assertThat(ids(cond), containsInAnyOrder(2L));
        assertThat(ids(CriteriaCondition.not(CriteriaCondition.lt(Element.of("stock",
                new ReferenceToken("minimumStock"))))), containsInAnyOrder(2L, 3L));
    }

    @Test
    void attributeInList() {
        var cond = CriteriaCondition.in(Element.of("stock", List.of(new ReferenceToken("minimumStock"), 20L)));
        assertThat(ids(cond), containsInAnyOrder(2L, 3L));
    }

    @Test
    void multiply() {
        assertThat(ids(compare(function("MULTIPLY", attr("price"), attr("quantity")), Condition.GREATER_THAN,
                constant(1100))), containsInAnyOrder(2L, 4L));
    }

    @Test
    void nestedArithmetic() {
        var expr = function("MULTIPLY", fn("ADD", attr("price"), attr("tax")), attr("quantity"));
        assertThat(ids(compare(expr, Condition.GREATER_THAN, constant(1000))), containsInAnyOrder(1L, 2L, 4L));
    }

    @Test
    void absOfDifference() {
        var expr = function("ABS", fn("SUBTRACT", attr("stock"), attr("minimumStock")));
        assertThat(ids(compare(expr, Condition.GREATER_EQUALS_THAN, constant(10))), containsInAnyOrder(3L));
    }

    @Test
    void nativeOnRightSide() {
        assertThat(ids(compare(new CriteriaOperand.Attribute("stock"), Condition.EQUALS,
                function("ADD", attr("minimumStock"), lit(-5)))),
                containsInAnyOrder(1L));
    }

    @Test
    void negateAndPositive() {
        assertThat(ids(compare(function("NEGATE", attr("stock")), Condition.EQUALS, constant(-20))),
                containsInAnyOrder(3L));
        assertThat(ids(compare(function("POSITIVE", attr("stock")), Condition.EQUALS, constant(20))),
                containsInAnyOrder(3L));
    }

    @Test
    void integerAndDecimalDivision() {
        assertThat(ids(compare(function("DIVIDE", attr("stock"), lit(3)), Condition.EQUALS, constant(1))),
                containsInAnyOrder(1L));
        assertThat(ids(compare(function("DIVIDE", attr("price"), lit(4)), Condition.EQUALS,
                constant(new java.math.BigDecimal("2.50")))), containsInAnyOrder(1L));
    }

    @Test
    void concat() {
        var expr = function("CONCAT", fn("CONCAT", attr("firstName"), lit(" ")), attr("lastName"));
        assertThat(ids(compare(expr, Condition.EQUALS, constant("Ada Lovelace"))), containsInAnyOrder(1L));
    }

    @Test
    void upperOfConcatIgnoresRowsWithNullOperand() {
        var expr = function("UPPER", fn("CONCAT", attr("firstName"), attr("lastName")));
        assertThat(ids(compare(expr, Condition.EQUALS, constant("GRACE"))), is(empty()));
        assertThat(ids(compare(expr, Condition.EQUALS, constant("SMITHSMITH"))), containsInAnyOrder(2L));
    }

    @Test
    void likeEscapesUnderscore() {
        var like = function("LIKE", attr("code"), lit("ABC!_%"), lit("!"));
        assertThat(ids(compare(like, Condition.EQUALS, constant(true))), containsInAnyOrder(1L));
    }

    @Test
    void likeEscapesTheEscapeCharacter() {
        var like = function("LIKE", attr("code"), lit("ABC!!!_%"), lit("!"));
        assertThat(ids(compare(like, Condition.EQUALS, constant(true))), containsInAnyOrder(4L));
    }

    @Test
    void likeEscapesPercent() {
        var like = function("LIKE", attr("code"), lit("%0!%%"), lit("!"));
        assertThat(ids(compare(like, Condition.EQUALS, constant(true))), containsInAnyOrder(3L));
    }

    @Test
    void notLike() {
        var like = function("LIKE", attr("code"), lit("ABC!_%"), lit("!"));
        var cond = CriteriaCondition.not(compare(like, Condition.EQUALS, constant(true)));
        assertThat(ids(cond), containsInAnyOrder(2L, 3L, 4L));
    }

    @Test
    void likeWithAttributePattern() {
        var like = function("LIKE", attr("code"), attr("code"), lit("!"));
        assertThat(ids(compare(like, Condition.EQUALS, constant(true))), containsInAnyOrder(1L, 2L, 3L));
    }

    @Test
    void invalidEscapeIsRejected() {
        var like = function("LIKE", attr("code"), lit("A%"), lit("%"));
        assertThrows(IllegalArgumentException.class, () -> ids(compare(like, Condition.EQUALS, constant(true))));
        var longEscape = function("LIKE", attr("code"), lit("A%"), lit("!!"));
        assertThrows(IllegalArgumentException.class, () -> ids(compare(longEscape, Condition.EQUALS, constant(true))));
    }

    @Test
    void ordinaryLikeWithNullPatternDoesNotMatchTheStringNull() {
        em().persist(new ScalarItem(9).code("null"));
        em().flush();
        assertThat(ids(CriteriaCondition.like(Element.of("code", null))), is(empty()));
    }

    @Test
    void unknownOperationIsRejected() {
        assertThrows(UnsupportedOperationException.class, () -> ids(compare(function("SQRT", attr("stock")),
                Condition.EQUALS, constant(1))));
    }

    @Test
    void countAndDeleteUseTheSameExpression() {
        var cond = compare(function("MULTIPLY", attr("price"), attr("quantity")), Condition.GREATER_THAN,
                constant(1100));
        assertThat(template.count(SelectQuery.builder().from(ENTITY).where(cond).build()), is(2L));
        template.delete(DeleteQuery.builder().from(ENTITY).where(cond).build());
        em().clear();
        assertThat(ids(CriteriaCondition.gte("stock", 0)), containsInAnyOrder(1L, 3L));
    }
}
