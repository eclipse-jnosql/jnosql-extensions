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

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;

import java.math.BigDecimal;

/** Fixture with numeric and text attributes, used to verify scalar operations. */
@Entity(name = "ScalarItem")
public class ScalarItem {

    @Id
    private long id;

    @Column
    private long stock;

    @Column(name = "minimum_stock")
    private long minimumStock;

    @Column(name = "previous_stock")
    private long previousStock;

    @Column
    private long quantity;

    @Column(precision = 12, scale = 2)
    private BigDecimal price;

    @Column(precision = 12, scale = 2)
    private BigDecimal tax;

    @Column(name = "first_name")
    private String firstName;

    @Column(name = "last_name")
    private String lastName;

    @Column(name = "full_name")
    private String fullName;

    @Column
    private String code;

    public ScalarItem() {
    }

    public ScalarItem(long id) {
        this.id = id;
    }

    public ScalarItem stock(long stock, long minimumStock) {
        this.stock = stock;
        this.minimumStock = minimumStock;
        return this;
    }

    public ScalarItem money(String price, String tax, long quantity) {
        this.price = new BigDecimal(price);
        this.tax = new BigDecimal(tax);
        this.quantity = quantity;
        return this;
    }

    public ScalarItem names(String firstName, String lastName) {
        this.firstName = firstName;
        this.lastName = lastName;
        return this;
    }

    public ScalarItem code(String code) {
        this.code = code;
        return this;
    }

    public long getId() {
        return id;
    }

    public long getStock() {
        return stock;
    }

    public long getMinimumStock() {
        return minimumStock;
    }

    public long getPreviousStock() {
        return previousStock;
    }

    public long getQuantity() {
        return quantity;
    }

    public BigDecimal getPrice() {
        return price;
    }

    public BigDecimal getTax() {
        return tax;
    }

    public String getFirstName() {
        return firstName;
    }

    public String getLastName() {
        return lastName;
    }

    public String getFullName() {
        return fullName;
    }

    public String getCode() {
        return code;
    }
}
