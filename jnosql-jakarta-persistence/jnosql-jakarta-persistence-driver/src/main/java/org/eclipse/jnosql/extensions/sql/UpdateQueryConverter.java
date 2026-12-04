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
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import org.eclipse.jnosql.communication.ReferenceToken;
import org.eclipse.jnosql.communication.function.FunctionArgument;
import org.eclipse.jnosql.communication.function.NativeFunction;
import org.eclipse.jnosql.communication.semistructured.CriteriaCondition;
import org.eclipse.jnosql.communication.semistructured.Element;
import org.eclipse.jnosql.communication.semistructured.UpdateQuery;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

final class UpdateQueryConverter extends QueryConverterSupport {

    private static final NativeExpressionConverter EXPRESSION_CONVERTER =
            new NativeExpressionConverter(QueryConverterSupport::resolvePath);

    UpdateQueryConverter(EntityManager manager) {
        super(manager);
    }

    <T> Query convert(UpdateQuery query) {

        Class<T> type = resolveEntity(query.name());

        CriteriaBuilder criteriaBuilder = manager.getCriteriaBuilder();
        CriteriaUpdate<T> criteriaUpdate = criteriaBuilder.createCriteriaUpdate(type);

        Root<T> root = criteriaUpdate.from(type);

        applySets(query.sets(), root, criteriaUpdate);

        query.where().ifPresent(condition ->
                applyCondition(condition, criteriaBuilder, root, criteriaUpdate)
        );

        return manager.createQuery(criteriaUpdate);
    }

    /*
     * Ordinary and evaluated values are assigned as values. A ReferenceToken and a NativeFunction are translated to
     * Criteria expressions, so the database calculates them in a single bulk UPDATE. Every assignment is translated
     * and validated before the first one is applied, so a rejected assignment never reaches the database.
     */
    @SuppressWarnings("unchecked")
    private void applySets(
            List<Element> sets,
            Root<?> root,
            CriteriaUpdate<?> criteriaUpdate) {

        requireIndependentAssignments(sets);
        CriteriaBuilder builder = manager.getCriteriaBuilder();
        List<Runnable> assignments = new ArrayList<>();

        for (Element element : sets) {

            String property = element.name();
            Object value = element.get();

            Path<Object> path = (Path<Object>) resolvePath(root, property, manager);
            Expression<?> expression = EXPRESSION_CONVERTER.expressionOf(value, builder, root, manager);

            if (expression == null) {
                assignments.add(() -> criteriaUpdate.set(path, value));
            } else {
                requireAssignable(property, path, expression);
                assignments.add(() -> setExpression(criteriaUpdate, path, (Expression<Object>) expression));
            }
        }
        assignments.forEach(Runnable::run);
    }

    private static <Y> void setExpression(CriteriaUpdate<?> update, Path<Y> path, Expression<? extends Y> expression) {
        update.set(path, expression);
    }

    private static void requireAssignable(String property, Path<?> target, Expression<?> expression) {
        if (expression instanceof Predicate) {
            throw new UnsupportedOperationException("A boolean expression cannot be assigned to " + property);
        }
        Class<?> targetType = NativeExpressionConverter.boxed(target.getJavaType());
        Class<?> valueType = NativeExpressionConverter.boxed(expression.getJavaType());
        if (targetType == null || valueType == null) {
            return;
        }
        boolean numericTarget = Number.class.isAssignableFrom(targetType);
        boolean numericValue = Number.class.isAssignableFrom(valueType);
        boolean textTarget = String.class.equals(targetType);
        boolean textValue = String.class.equals(valueType);
        if ((numericTarget && textValue) || (textTarget && numericValue)) {
            throw new UnsupportedOperationException("The assignment to " + property + " of type "
                    + targetType.getSimpleName() + " is not compatible with an expression of type "
                    + valueType.getSimpleName());
        }
    }

    /*
     * An assignment may read the attribute it assigns (stock = stock - 1), but not an attribute assigned by
     * another one (previousStock = stock). SQL databases do not agree on whether such a reference sees the value
     * before or after the update, so the combination is rejected instead of depending on the database.
     */
    private static void requireIndependentAssignments(List<Element> sets) {
        for (Element element : sets) {
            Set<String> references = new HashSet<>();
            collectReferences(element.get(), references);
            for (Element other : sets) {
                if (other != element && references.stream().anyMatch(ref -> overlaps(ref, other.name()))) {
                    throw new UnsupportedOperationException("The assignment to " + element.name()
                            + " references " + other.name() + ", which is assigned by the same update. "
                            + "The order of such assignments is not portable");
                }
            }
        }
    }

    private static boolean overlaps(String reference, String target) {
        return reference.equals(target) || reference.startsWith(target + ".") || target.startsWith(reference + ".");
    }

    private static void collectReferences(Object value, Set<String> references) {
        if (value instanceof ReferenceToken token) {
            references.add(token.value());
        } else if (value instanceof NativeFunction function) {
            for (FunctionArgument argument : function.arguments()) {
                if (argument instanceof FunctionArgument.AttributePath path) {
                    references.add(path.path());
                } else if (argument instanceof FunctionArgument.NativeArgument nested) {
                    collectReferences(nested.function(), references);
                }
            }
        }
    }

    <T> void applyCondition(
            CriteriaCondition criteriaCondition,
            CriteriaBuilder criteriaBuilder,
            Root<T> root,
            CriteriaUpdate<T> criteriaUpdate) {

        if (criteriaCondition == null) {
            return;
        }

        var predicate = PREDICATE_CONVERTER.toPredicate(criteriaCondition, criteriaBuilder, root, manager);

        if (predicate != null) {
            criteriaUpdate.where(predicate);
        }
    }
}