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
package org.eclipse.jnosql.jakartapersistence.glassfish;

import jakarta.data.page.Page;
import jakarta.data.page.PageRequest;
import jakarta.data.repository.DataRepository;
import jakarta.data.repository.Param;
import jakarta.data.repository.Query;
import jakarta.data.repository.Repository;
import jakarta.transaction.Transactional;

/**
 * Method-level {@code @Transactional} on repository methods: {@code REQUIRES_NEW} gives the method its own
 * transaction committed at the method end, so the returned {@link Page} must be preloaded; an unannotated method
 * keeps the pre-existing driver behavior.
 */
@Repository(dataStore = "gfItems")
public interface MethodLevelPageItemRepository extends DataRepository<Item, Long> {

    @Transactional(Transactional.TxType.REQUIRES_NEW)
    @Query("SELECT i FROM GfItem i WHERE i.name LIKE :prefix ORDER BY i.id")
    Page<Item> findRequiresNew(@Param("prefix") String prefix, PageRequest pageRequest);

    @Query("SELECT i FROM GfItem i WHERE i.name LIKE :prefix ORDER BY i.id")
    Page<Item> findPlain(@Param("prefix") String prefix, PageRequest pageRequest);
}
