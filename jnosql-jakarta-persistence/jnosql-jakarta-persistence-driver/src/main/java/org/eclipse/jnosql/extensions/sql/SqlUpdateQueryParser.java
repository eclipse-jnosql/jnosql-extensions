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

import org.eclipse.jnosql.communication.query.data.UpdateProvider;
import org.eclipse.jnosql.communication.semistructured.CommunicationObserverParser;
import org.eclipse.jnosql.communication.semistructured.UpdateQueryParams;
import org.eclipse.jnosql.communication.semistructured.UpdateQueryParser;

/**
 * Parses an update statement with the core {@link UpdateQueryParser}, which owns the assignment conversion:
 * independent expressions are evaluated, while attribute references and native functions are kept as structured
 * values for {@link UpdateQueryConverter} to translate to Criteria expressions.
 */
final class SqlUpdateQueryParser {

    private final UpdateQueryParser parser = new UpdateQueryParser();

    SqlPreparedStatement prepare(String query, SqlTemplate template) {
        var parsed = getQuery(query);
        return SqlPreparedStatement.update(parsed.updateQuery(), parsed.params(), query, template,
                p -> getQuery(query));
    }

    private UpdateQueryParams getQuery(String query) {
        var updateQuery = UpdateProvider.INSTANCE.apply(query);
        return parser.apply(updateQuery, CommunicationObserverParser.EMPTY);
    }
}
