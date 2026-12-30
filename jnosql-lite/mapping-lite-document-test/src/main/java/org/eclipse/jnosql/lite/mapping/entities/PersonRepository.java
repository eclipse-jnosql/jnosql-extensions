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

import jakarta.data.page.Page;
import jakarta.data.page.PageRequest;
import jakarta.data.repository.Delete;
import jakarta.data.repository.Insert;
import jakarta.data.repository.Param;
import jakarta.data.repository.Query;
import jakarta.data.repository.Repository;
import jakarta.data.repository.Save;
import jakarta.data.repository.Update;
import org.eclipse.jnosql.mapping.NoSQLRepository;

import java.util.List;

@Repository
public interface PersonRepository extends NoSQLRepository<Person, Long> {

    List<Person> findByName(String name);

    List<Person> findByNameOrderById(String name);

    Page<Person> findByName(String name, PageRequest pageRequest);

    @Query("from Person where name = :name")
    List<Person> query(@Param("name") String name);

    boolean existsByName(String name);

    long countByName(String name);

    void deleteByName(String name);
    @Insert
    Person insertPerson(Person person);

    @Insert
    void insertPersonVoid(Person person);

    @Insert
    List<Person> insertIterable(List<Person> people);

    @Insert
    void insertIterableVoid(List<Person> people);

    @Insert
    Person[] insertArray(Person[] people);

    @Insert
    void insertArrayVoid(Person[] people);

    @Save
    Person savePerson(Person person);

    @Save
    void savePersonVoid(Person person);

    @Save
    List<Person> saveIterable(List<Person> people);

    @Save
    void saveIterableVoid(List<Person> people);

    @Save
    Person[] saveArray(Person[] people);

    @Save
    void saveArrayVoid(Person[] people);

    @Update
    Person updatePerson(Person person);

    @Update
    void updatePersonVoid(Person person);

    @Update
    List<Person> updateIterable(List<Person> people);

    @Update
    void updateIterableVoid(List<Person> people);

    @Update
    Person[] updateArray(Person[] people);

    @Update
    void updateArrayVoid(Person[] people);

    @Delete
    void deletePersonVoid(Person person);

    @Delete
    void deleteIterableVoid(List<Person> people);

    @Delete
    void deleteArrayVoid(Person[] people);

    @Query("where name = :name")
    List<Person> query2(@Param("name") String name);
}
