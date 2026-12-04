/*
 *  Copyright (c) 2026 Contributors to the Eclipse Foundation
 *   All rights reserved. This program and the accompanying materials
 *   are made available under the terms of the Eclipse Public License 2.0
 *   and Apache License v2.0 which accompanies this distribution.
 *   The Eclipse Public License is available at https://www.eclipse.org/legal/epl-2.0
 *   and the Apache License v2.0 is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 *   You may elect to redistribute this code under either of these licenses.
 */
package org.eclipse.jnosql.jakartapersistence.wildfly;

import jakarta.data.page.Page;
import jakarta.data.page.PageRequest;
import jakarta.data.repository.DataRepository;
import jakarta.data.repository.Param;
import jakarta.data.repository.Query;
import jakarta.data.repository.Repository;
import jakarta.transaction.Transactional;

/**
 * The shape reported in https://github.com/eclipse-ee4j/glassfish/issues/25941, run on WildFly to verify that
 * the transaction-token detection works the same way on its transaction manager and CDI implementation.
 */
@Repository(dataStore = "wfItems")
@Transactional
public interface InterfaceTransactionalPageItemRepository extends DataRepository<Item, Long> {

    @Query("SELECT i FROM WfItem i WHERE i.name LIKE :prefix ORDER BY i.id")
    Page<Item> findByNameLike(@Param("prefix") String prefix, PageRequest pageRequest);
}
