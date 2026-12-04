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
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import org.eclipse.jnosql.communication.Condition;
import org.eclipse.jnosql.communication.ReferenceToken;
import org.eclipse.jnosql.communication.Value;
import org.eclipse.jnosql.communication.function.FunctionArgument;
import org.eclipse.jnosql.communication.function.NativeFunction;
import org.eclipse.jnosql.communication.semistructured.CriteriaCondition;
import org.eclipse.jnosql.communication.semistructured.CriteriaOperand;
import org.eclipse.jnosql.communication.semistructured.Element;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("PredicateConverter with scalar operations")
@SuppressWarnings({"unchecked", "rawtypes"})
class ScalarPredicateConverterTest {

    @Mock
    private CriteriaBuilder cb;

    @Mock
    private Root<?> root;

    @Mock
    private EntityManager entityManager;

    @Mock
    private Path<Integer> stock;

    @Mock
    private Path<Integer> minimumStock;

    @Mock
    private Path<String> firstName;

    @Mock
    private Path<String> lastName;

    @Mock
    private Path<String> code;

    @Mock
    private Expression<Integer> number;

    @Mock
    private Expression<String> text;

    @Mock
    private Expression<Integer> literal;

    @Mock
    private Expression<Character> nullEscape;

    @Mock
    private Predicate predicate;

    @Mock
    private Predicate negated;

    private PredicateConverter converter;

    @BeforeEach
    void setUp() {
        Map<String, Path<?>> paths = Map.of("stock", stock, "minimumStock", minimumStock,
                "firstName", firstName, "lastName", lastName, "code", code);
        converter = new PredicateConverter((r, property, em) -> paths.get(property));
        when(stock.getJavaType()).thenReturn((Class) Integer.class);
        when(minimumStock.getJavaType()).thenReturn((Class) Integer.class);
        when(firstName.getJavaType()).thenReturn((Class) String.class);
        when(lastName.getJavaType()).thenReturn((Class) String.class);
        when(code.getJavaType()).thenReturn((Class) String.class);
        when(number.getJavaType()).thenReturn((Class) Integer.class);
        when(text.getJavaType()).thenReturn((Class) String.class);
        when(literal.getJavaType()).thenReturn((Class) Integer.class);
        when(cb.literal(any())).thenReturn((Expression) literal);
    }

    private static NativeFunction function(String name, FunctionArgument... arguments) {
        return NativeFunction.of(name, arguments);
    }

    private Predicate convert(CriteriaCondition condition) {
        return converter.toPredicate(condition, cb, root, entityManager);
    }

    @Test
    @DisplayName("Should compare two attributes without any function")
    void shouldCompareAttributes() {
        when(cb.lessThan((Expression) stock, (Expression) minimumStock)).thenReturn(predicate);

        var result = convert(CriteriaCondition.lt(Element.of("stock", new ReferenceToken("minimumStock"))));

        assertThat(result).isSameAs(predicate);
        verify(cb, never()).lessThan((Expression) any(), (Comparable) any());
    }

    @Test
    @DisplayName("Should compare equal attributes with an expression comparison, not a literal comparison")
    void shouldCompareAttributesForEquality() {
        when(cb.equal(firstName, lastName)).thenReturn(predicate);

        var result = convert(CriteriaCondition.eq(Element.of("firstName", new ReferenceToken("lastName"))));

        assertThat(result).isSameAs(predicate);
        verify(cb, never()).equal(firstName, "lastName");
    }

    @Test
    @DisplayName("Should translate an arithmetic function in a comparison")
    void shouldTranslateArithmetic() {
        when(cb.sum(any(Expression.class), any(Expression.class))).thenReturn((Expression) number);

        var condition = CriteriaCondition.of(
                new CriteriaOperand.Function(function("ADD", FunctionArgument.attribute("stock"),
                        FunctionArgument.attribute("minimumStock"))),
                Condition.GREATER_THAN, new CriteriaOperand.Constant(Value.of(10)));

        convert(condition);
        verify(cb).sum(stock, minimumStock);
    }

    @Test
    @DisplayName("Should translate every arithmetic operation to the matching CriteriaBuilder method")
    void shouldTranslateEveryArithmeticOperation() {
        when(cb.sum(any(Expression.class), any(Expression.class))).thenReturn((Expression) number);
        when(cb.diff(any(Expression.class), any(Expression.class))).thenReturn((Expression) number);
        when(cb.prod(any(Expression.class), any(Expression.class))).thenReturn((Expression) number);
        when(cb.quot(any(Expression.class), any(Expression.class))).thenReturn((Expression) number);
        when(cb.neg(any(Expression.class))).thenReturn((Expression) number);

        for (String operation : new String[]{"ADD", "SUBTRACT", "MULTIPLY", "DIVIDE"}) {
            convert(CriteriaCondition.of(new CriteriaOperand.Function(function(operation,
                            FunctionArgument.attribute("stock"), FunctionArgument.attribute("minimumStock"))),
                    Condition.EQUALS, new CriteriaOperand.Constant(Value.of(1))));
        }
        convert(CriteriaCondition.of(new CriteriaOperand.Function(function("NEGATE",
                        FunctionArgument.attribute("stock"))),
                Condition.EQUALS, new CriteriaOperand.Constant(Value.of(1))));

        verify(cb).sum(stock, minimumStock);
        verify(cb).diff(stock, minimumStock);
        verify(cb).prod(stock, minimumStock);
        verify(cb).quot(stock, minimumStock);
        verify(cb).neg(stock);
    }

    @Test
    @DisplayName("Should translate nested concatenation")
    void shouldTranslateConcat() {
        when(cb.concat(any(Expression.class), any(Expression.class))).thenReturn((Expression) text);
        when(cb.upper(text)).thenReturn(text);
        when(cb.equal(any(Expression.class), any(Object.class))).thenReturn(predicate);

        var concat = function("CONCAT", FunctionArgument.attribute("firstName"),
                FunctionArgument.attribute("lastName"));
        var condition = CriteriaCondition.of(new CriteriaOperand.Function(
                        function("UPPER", FunctionArgument.function(concat))),
                Condition.EQUALS, new CriteriaOperand.Constant(Value.of("ANNANN")));

        assertThat(convert(condition)).isSameAs(predicate);
        verify(cb).concat(firstName, lastName);
        verify(cb).upper(text);
    }

    @Test
    @DisplayName("Should translate LIKE with ESCAPE to the overload accepting an escape character")
    void shouldTranslateLikeEscape() {
        when(cb.literal("ABC!_%")).thenReturn((Expression) text);
        when(cb.like(code, text, '!')).thenReturn(predicate);

        var like = function("LIKE", FunctionArgument.attribute("code"), FunctionArgument.literal("ABC!_%"),
                FunctionArgument.literal("!"));
        var condition = CriteriaCondition.of(new CriteriaOperand.Function(like), Condition.EQUALS,
                new CriteriaOperand.Constant(Value.of(true)));

        assertThat(convert(condition)).isSameAs(predicate);
    }

    @Test
    @DisplayName("Should translate NOT LIKE with ESCAPE to a negated predicate")
    void shouldTranslateNotLikeEscape() {
        when(cb.literal("ABC!_%")).thenReturn((Expression) text);
        when(cb.like(code, text, '!')).thenReturn(predicate);
        when(cb.not(predicate)).thenReturn(negated);

        var like = function("LIKE", FunctionArgument.attribute("code"), FunctionArgument.literal("ABC!_%"),
                FunctionArgument.literal("!"));
        var condition = CriteriaCondition.of(new CriteriaOperand.Function(like), Condition.EQUALS,
                new CriteriaOperand.Constant(Value.of(true))).negate();

        assertThat(convert(condition)).isSameAs(negated);
    }

    @Test
    @DisplayName("Should reject a wildcard as the escape character")
    void shouldRejectWildcardEscape() {
        var like = function("LIKE", FunctionArgument.attribute("code"), FunctionArgument.literal("A%"),
                FunctionArgument.literal("%"));
        var condition = CriteriaCondition.of(new CriteriaOperand.Function(like), Condition.EQUALS,
                new CriteriaOperand.Constant(Value.of(true)));

        assertThatThrownBy(() -> convert(condition)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("Should reject an unknown native operation instead of dropping the predicate")
    void shouldRejectUnknownOperation() {
        var condition = CriteriaCondition.of(new CriteriaOperand.Function(function("SOUNDEX",
                        FunctionArgument.attribute("code"))),
                Condition.EQUALS, new CriteriaOperand.Constant(Value.of("A")));

        assertThatThrownBy(() -> convert(condition)).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("Should keep an ordinary comparison unchanged")
    void shouldKeepOrdinaryComparison() {
        when(cb.equal(code, "A")).thenReturn(predicate);

        assertThat(convert(CriteriaCondition.eq(Element.of("code", "A")))).isSameAs(predicate);
    }

    @Test
    @DisplayName("Should translate an IN list with a stored attribute item as an expression")
    void shouldTranslateInWithReference() {
        CriteriaBuilder.In in = org.mockito.Mockito.mock(CriteriaBuilder.In.class);
        when(cb.in(stock)).thenReturn(in);

        convert(CriteriaCondition.in(Element.of("stock",
                java.util.List.of(Value.of(new ReferenceToken("minimumStock")), Value.of(3)))));

        verify(in).value((Expression) minimumStock);
        verify(in).value((Expression) literal);
    }
}
