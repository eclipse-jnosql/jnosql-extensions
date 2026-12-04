/*
 *  Copyright (c) 2026 Contributors to the Eclipse Foundation
 *   All rights reserved. This program and the accompanying materials
 *   are made available under the terms of the Eclipse Public License 2.0
 *   and Apache License v2.0 which accompanies this distribution.
 *   The Eclipse Public License is available at https://www.eclipse.org/legal/epl-2.0
 *   and the Apache License v2.0 is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 *   You may elect to redistribute this code under either of these licenses.
 *
 *   Contributors:
 *
 *   Otavio Santana
 */
package org.eclipse.jnosql.extensions.sql;

import jakarta.data.exceptions.NonUniqueResultException;
import org.eclipse.jnosql.communication.Params;
import org.eclipse.jnosql.communication.QueryException;
import org.eclipse.jnosql.communication.semistructured.CommunicationPreparedStatement;
import org.eclipse.jnosql.communication.semistructured.DeleteQuery;
import org.eclipse.jnosql.communication.semistructured.SelectQuery;
import org.eclipse.jnosql.communication.semistructured.UpdateQuery;
import org.eclipse.jnosql.communication.semistructured.UpdateQueryParams;
import org.eclipse.jnosql.mapping.PreparedStatement;

import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;


/**
 * This class represents a SQL-specific implementation of {@link PreparedStatement}. It provides methods for binding
 * query parameters, retrieving results, and determining if the query is a count query.
 *
 * <p>This implementation is designed to integrate with Jakarta Persistence and JNoSQL
 * to support SQL-based query execution in a type-safe manner.</p>
 *
 * <p>Methods marked with {@link Override} provide concrete implementations of the
 * {@link PreparedStatement} interface.</p>
 *
 * <p>Note: This class does not execute actual queries or interact with a database;
 * rather, it serves as a minimal implementation framework for managing SQL queries in preparation for execution.</p>
 */
public final class SqlPreparedStatement implements PreparedStatement {

    private static final UnaryOperator<SelectQuery> SELECT_MAPPER_DEFAULT = s -> s;

    private final SelectQuery selectQuery;

    private final DeleteQuery deleteQuery;

    private final UpdateQuery updateQuery;

    private final CommunicationPreparedStatement.PreparedStatementType type;

    private final Params params;

    private final String query;

    private final List<String> paramsLeft;

    private final SqlTemplate manager;

    private final Function<Params, ?> rebuild;

    private final Map<String, Object> bound = new HashMap<>();

    private UnaryOperator<SelectQuery> selectMapper = SELECT_MAPPER_DEFAULT;

    private SqlPreparedStatement(SelectQuery selectQuery, DeleteQuery deleteQuery,
                                 UpdateQuery updateQuery,
                                 CommunicationPreparedStatement.PreparedStatementType type,
                                 Params params,
                                 String query,
                                 List<String> paramsLeft,
                                 SqlTemplate manager,
                                 Function<Params, ?> rebuild) {

        this.selectQuery = selectQuery;
        this.deleteQuery = deleteQuery;
        this.updateQuery = updateQuery;
        this.type = type;
        this.params = params;
        this.query = query;
        this.paramsLeft = paramsLeft;
        this.manager = manager;
        this.rebuild = rebuild;
    }

    @Override
    public PreparedStatement bind(String name, Object value) {
        Objects.requireNonNull(name, "name is required");
        Objects.requireNonNull(value, "value is required");

        paramsLeft.removeIf(name::equals);
        bound.put(name, value);
        params.bind(name, value);
        return this;
    }

    public PreparedStatement bind(int index, Object value) {
        Objects.requireNonNull(value, "value is required");

        if (index < 1) {
            throw new IllegalArgumentException("The index should be greater than zero");
        }

        var name = "?" + index;
        paramsLeft.removeIf(name::equals);
        bound.put(name, value);
        params.bind(name, value);
        return this;
    }

    /**
     * Rebuilds the query for one execution with the values bound at this moment, so memoized
     * function results are never shared between executions.
     */
    @SuppressWarnings("unchecked")
    private <Q> Q fresh(Q query) {
        Params initial = new Params();
        Object built = rebuild.apply(initial);
        Q rebuilt = (Q) built;
        Params current = initial;
        if (built instanceof UpdateQueryParams parsed) {
            current = parsed.params();
            rebuilt = (Q) parsed.updateQuery();
        }
        Params target = current;
        bound.entrySet().stream()
                .sorted(java.util.Comparator.comparingInt(entry -> entry.getKey().length()))
                .forEach(entry -> target.bind(entry.getKey(), entry.getValue()));
        return rebuilt;
    }

    public Optional<SelectQuery> select() {
        return Optional.ofNullable(selectQuery);
    }

    public CommunicationPreparedStatement.PreparedStatementType getType() {
        return type;
    }

    @SuppressWarnings("unchecked")
    @Override
    public <T> Stream<T> result() {
        if (!paramsLeft.isEmpty()) {
            throw new QueryException("Check all the parameters before execute the query, params left: " + paramsLeft);
        }
        switch (type) {
            case SELECT -> {
                return manager.select(operator().apply(fresh(selectQuery)));
            }
            case DELETE -> {
                manager.delete(fresh(deleteQuery));
                return Stream.empty();
            }
            case UPDATE -> {
                manager.update(fresh(updateQuery));
                return Stream.empty();
            }
            case COUNT -> {
                return Stream.of((T) Long.valueOf(manager.count(fresh(selectQuery))));
            }
            default -> throw new UnsupportedOperationException("there is not support to operation type: " + type);
        }
    }

    @Override
    public <T> Optional<T> singleResult() {
        Stream<T> entities = result();
        final Iterator<T> iterator = entities.iterator();

        if (!iterator.hasNext()) {
            return Optional.empty();
        }
        final T next = iterator.next();
        if (!iterator.hasNext()) {
            return Optional.of(next);
        }
        throw new NonUniqueResultException("The select returns more than one entity, select: " + query);
    }

    @Override
    public long count() {
        if (!paramsLeft.isEmpty()) {
            throw new QueryException("Check all the parameters before execute the query, params left: " + paramsLeft);
        }
        if (CommunicationPreparedStatement.PreparedStatementType.COUNT.equals(type)) {
            return manager.count(fresh(selectQuery));
        }
        throw new IllegalArgumentException("The count operation is only allowed for COUNT queries");
    }

    @Override
    public boolean isCount() {
        return false;
    }

    public UnaryOperator<SelectQuery> operator() {
        return this.selectMapper;
    }

    public void setSelectMapper(UnaryOperator<SelectQuery> selectMapper) {
        Objects.requireNonNull(selectMapper, "selectMapper is required");
        this.selectMapper = selectMapper;
    }

    static SqlPreparedStatement select(
            SelectQuery selectQuery,
            Params params,
            String query,
            SqlTemplate template,
            Function<Params, ?> rebuild) {
        if (selectQuery.isCount()) {
            return new SqlPreparedStatement(selectQuery,
                    null, null, CommunicationPreparedStatement.PreparedStatementType.COUNT, params, query,
                    params.getParametersNames(), template, rebuild);
        } else {
            return new SqlPreparedStatement(selectQuery,
                    null, null, CommunicationPreparedStatement.PreparedStatementType.SELECT, params, query,
                    params.getParametersNames(), template, rebuild);
        }

    }

    static SqlPreparedStatement delete(DeleteQuery deleteQuery,
                                       Params params,
                                       String query,
                                       SqlTemplate template,
                                       Function<Params, ?> rebuild) {

        return new SqlPreparedStatement(null,
                deleteQuery, null, CommunicationPreparedStatement.PreparedStatementType.DELETE, params,
                query,
                params.getParametersNames(),
                template, rebuild);

    }

    static SqlPreparedStatement update(UpdateQuery updateQuery,
                                       Params params,
                                       String query,
                                       SqlTemplate template,
                                       Function<Params, ?> rebuild) {
        return new SqlPreparedStatement(null, null,
                updateQuery,
                CommunicationPreparedStatement.PreparedStatementType.UPDATE, params, query,
                params.getParametersNames(), template, rebuild);

    }
}
