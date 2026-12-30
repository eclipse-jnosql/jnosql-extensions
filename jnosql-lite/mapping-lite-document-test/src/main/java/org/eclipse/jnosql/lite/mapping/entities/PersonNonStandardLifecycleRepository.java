/*
 *  Copyright (c) 2023 Contributors to the Eclipse Foundation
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
package org.eclipse.jnosql.lite.mapping.entities;

import jakarta.data.repository.Delete;
import jakarta.data.repository.Insert;
import jakarta.data.repository.Repository;
import jakarta.data.repository.Save;
import jakarta.data.repository.Update;
import org.eclipse.jnosql.mapping.NoSQLRepository;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Lifecycle methods with return types outside the Jakarta Data specification. They are intentionally invalid:
 * they exercise the Lite code generation for those return types, so this repository is compiled with the
 * persistence validation in {@code WARN} mode (see the module pom).
 */
@Repository
public interface PersonNonStandardLifecycleRepository extends NoSQLRepository<Person, Long> {

    @Insert
    int insertPersonInt(Person person);

    @Insert
    long insertPersonLong(Person person);

    @Insert
    int insertIterableInt(List<Person> people);

    @Insert
    long insertIterableLong(List<Person> people);

    @Insert
    int insertArrayInt(Person[] people);

    @Insert
    long insertArrayLong(Person[] people);

    @Insert
    CompletableFuture<Person> insertAsync(Person person);

    @Save
    int savePersonInt(Person person);

    @Save
    long savePersonLong(Person person);

    @Save
    int saveIterableInt(List<Person> people);

    @Save
    long saveIterableLong(List<Person> people);

    @Save
    int saveArrayInt(Person[] people);

    @Save
    long saveArrayLong(Person[] people);

    @Update
    int updatePersonInt(Person person);

    @Update
    long updatePersonLong(Person person);

    @Update
    int updateIterableInt(List<Person> people);

    @Update
    long updateIterableLong(List<Person> people);

    @Update
    int updateArrayInt(Person[] people);

    @Update
    long updateArrayLong(Person[] people);

    @Delete
    boolean deletePerson(Person person);

    @Delete
    int deletePersonInt(Person person);

    @Delete
    long deletePersonLong(Person person);

    @Delete
    boolean deleteIterable(List<Person> people);

    @Delete
    int deleteIterableInt(List<Person> people);

    @Delete
    long deleteIterableLong(List<Person> people);

    @Delete
    boolean deleteArray(Person[] people);

    @Delete
    int deleteArrayInt(Person[] people);

    @Delete
    long deleteArrayLong(Person[] people);
}
