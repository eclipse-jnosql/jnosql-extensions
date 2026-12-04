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
import jakarta.persistence.Query;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaUpdate;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.metamodel.EntityType;
import jakarta.persistence.metamodel.Metamodel;
import org.eclipse.jnosql.communication.ReferenceToken;
import org.eclipse.jnosql.communication.function.FunctionArgument;
import org.eclipse.jnosql.communication.function.NativeFunction;
import org.eclipse.jnosql.communication.semistructured.Element;
import org.eclipse.jnosql.communication.semistructured.UpdateQuery;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("UpdateQueryConverter with calculated assignments")
@SuppressWarnings({"unchecked", "rawtypes"})
class ScalarUpdateQueryConverterTest {

    @Mock
    private EntityManager manager;

    @Mock
    private Metamodel metamodel;

    @Mock
    private EntityType<Item> entityType;

    @Mock
    private CriteriaBuilder cb;

    @Mock
    private CriteriaUpdate<Item> update;

    @Mock
    private Root<Item> root;

    @Mock
    private Path<Integer> stock;

    @Mock
    private Path<Integer> minimumStock;

    @Mock
    private Path<String> name;

    @Mock
    private Path<String> fullName;

    @Mock
    private Expression<Integer> difference;

    @Mock
    private Expression<String> upper;

    @Mock
    private Expression<Integer> one;

    @Mock
    private Query query;

    private UpdateQueryConverter converter;

    static class Item {
    }

    @BeforeEach
    void setUp() {
        when(manager.getMetamodel()).thenReturn(metamodel);
        when(metamodel.getEntities()).thenReturn((Set) Set.of(entityType));
        when(entityType.getName()).thenReturn("Item");
        when(entityType.getJavaType()).thenReturn(Item.class);
        when(manager.getCriteriaBuilder()).thenReturn(cb);
        when(cb.createCriteriaUpdate(Item.class)).thenReturn(update);
        when(update.from(Item.class)).thenReturn(root);
        when(manager.createQuery(update)).thenReturn(query);
        when(root.get("stock")).thenReturn((Path) stock);
        when(root.get("minimumStock")).thenReturn((Path) minimumStock);
        when(root.get("name")).thenReturn((Path) name);
        when(root.get("fullName")).thenReturn((Path) fullName);
        when(stock.getJavaType()).thenReturn((Class) Integer.class);
        when(minimumStock.getJavaType()).thenReturn((Class) Integer.class);
        when(name.getJavaType()).thenReturn((Class) String.class);
        when(fullName.getJavaType()).thenReturn((Class) String.class);
        when(difference.getJavaType()).thenReturn((Class) Integer.class);
        when(upper.getJavaType()).thenReturn((Class) String.class);
        when(difference.getJavaType()).thenReturn((Class) Integer.class);
        when(cb.literal(any())).thenReturn((Expression) one);
        when(one.getJavaType()).thenReturn((Class) Integer.class);
        converter = new UpdateQueryConverter(manager);
    }

    private static NativeFunction function(String name, Object... arguments) {
        FunctionArgument[] converted = new FunctionArgument[arguments.length];
        for (int index = 0; index < arguments.length; index++) {
            converted[index] = arguments[index] instanceof FunctionArgument argument ? argument
                    : FunctionArgument.literal(arguments[index]);
        }
        return NativeFunction.of(name, converted);
    }

    private <Y> void verifyExpression(Path<Y> path, Expression<? extends Y> expression) {
        verify(update).set(path, expression);
    }

    @Test
    @DisplayName("Should keep ordinary assignments as values")
    void shouldKeepOrdinaryAssignments() {
        converter.convert(new Structure(List.of(Element.of("stock", 7)), null));

        verify(update).set((Path) stock, (Object) 7);
        verify(cb, never()).sum(any(Expression.class), any(Expression.class));
    }

    @Test
    @DisplayName("Should translate an arithmetic assignment to a Criteria expression")
    void shouldTranslateArithmetic() {
        when(cb.diff(any(Expression.class), any(Expression.class))).thenReturn((Expression) difference);

        converter.convert(new Structure(List.of(Element.of("stock",
                function("SUBTRACT", FunctionArgument.attribute("stock"), 1))), null));

        verify(cb).diff(any(Expression.class), any(Expression.class));
        verifyExpression(stock, difference);
        verify(manager).createQuery(update);
    }

    @Test
    @DisplayName("Should assign a referenced attribute as an expression and not as a literal")
    void shouldAssignReference() {
        converter.convert(new Structure(List.of(Element.of("stock", new ReferenceToken("minimumStock"))), null));

        verifyExpression(stock, minimumStock);
        verify(update, never()).set((Path) stock, (Object) "minimumStock");
    }

    @Test
    @DisplayName("Should translate a native standard function assignment")
    void shouldTranslateFunction() {
        when(cb.upper(name)).thenReturn(upper);

        converter.convert(new Structure(List.of(Element.of("name",
                function("UPPER", FunctionArgument.attribute("name")))), null));

        verifyExpression(name, upper);
    }

    @Test
    @DisplayName("Should reject an assignment referencing another assignment before applying any assignment")
    void shouldRejectCrossAssignment() {
        var sets = List.of(
                Element.of("stock", function("SUBTRACT", FunctionArgument.attribute("stock"), 1)),
                Element.of("minimumStock", new ReferenceToken("stock")));

        assertThatThrownBy(() -> converter.convert(new Structure(sets, null)))
                .isInstanceOf(UnsupportedOperationException.class);
        verify(update, never()).set(any(Path.class), any(Object.class));
        verify(manager, never()).createQuery(any(CriteriaUpdate.class));
    }

    @Test
    @DisplayName("Should reject a text expression assigned to a numeric attribute")
    void shouldRejectIncompatibleTypes() {
        when(cb.upper(name)).thenReturn(upper);

        var sets = List.of(Element.of("stock", function("UPPER", FunctionArgument.attribute("name"))));

        assertThatThrownBy(() -> converter.convert(new Structure(sets, null)))
                .isInstanceOf(UnsupportedOperationException.class);
        verify(manager, never()).createQuery(any(CriteriaUpdate.class));
    }

    @Test
    @DisplayName("Should reject an unknown operation before applying any assignment")
    void shouldRejectUnknownOperation() {
        var sets = List.of(Element.of("stock", 1),
                Element.of("name", function("SOUNDEX", FunctionArgument.attribute("name"))));

        assertThatThrownBy(() -> converter.convert(new Structure(sets, null)))
                .isInstanceOf(UnsupportedOperationException.class);
        verify(update, never()).set(any(Path.class), any(Object.class));
    }

    private record Structure(List<Element> sets, org.eclipse.jnosql.communication.semistructured.CriteriaCondition value)
            implements UpdateQuery {

        @Override
        public String name() {
            return "Item";
        }

        @Override
        public Optional<org.eclipse.jnosql.communication.semistructured.CriteriaCondition> where() {
            return Optional.ofNullable(value);
        }

        @Override
        public org.eclipse.jnosql.communication.semistructured.SelectQuery toSelectQuery() {
            return null;
        }
    }
}
