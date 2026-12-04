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
package org.eclipse.jnosql.extensions.sql.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Fixture for the scalar operation integration tests. The {@code minimumStock} attribute is mapped to a column
 * whose physical name differs from the Java attribute name.
 */
@Entity
public class ScalarItem {

    @Id
    public long id;

    @Column
    public String name;

    @Column
    public String firstName;

    @Column
    public String lastName;

    @Column
    public String fullName;

    @Column
    public String code;

    @Column
    public int stock;

    @Column(name = "MIN_STOCK_COLUMN")
    public int minimumStock;

    @Column
    public int previousStock;

    @Column
    public int quantity;

    @Column(precision = 12, scale = 2)
    public BigDecimal price;

    @Column(precision = 12, scale = 2)
    public BigDecimal tax;

    @Column
    public long income;

    @Column
    public long expenses;

    @Column
    public LocalDateTime updatedAt;

    public static ScalarItem of(long id) {
        ScalarItem item = new ScalarItem();
        item.id = id;
        return item;
    }
}
