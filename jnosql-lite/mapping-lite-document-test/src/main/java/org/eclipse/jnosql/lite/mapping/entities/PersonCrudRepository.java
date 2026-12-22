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
 *   Maximillian Arruda
 */
package org.eclipse.jnosql.lite.mapping.entities;

import jakarta.data.Order;
import jakarta.data.Sort;
import jakarta.data.page.CursoredPage;
import jakarta.data.page.Page;
import jakarta.data.page.PageRequest;
import jakarta.data.repository.By;
import jakarta.data.repository.Find;
import jakarta.data.repository.Insert;
import jakarta.data.repository.OrderBy;
import jakarta.data.repository.Param;
import jakarta.data.repository.Query;
import jakarta.data.repository.Repository;
import org.eclipse.jnosql.mapping.NoSQLRepository;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

@Repository
public interface PersonCrudRepository extends NoSQLRepository<Person, Long> {

    List<Person> findByName(String name);

    @Query("from Person where name = :name")
    List<Person> query(@Param("name") String name);

    @Query("where name = :name")
    List<Person> query2(@Param("name") String name);

    boolean existsByName(String name);

    long countByName(String name);

    void deleteByName(String name);

    default Map<Boolean, List<Person>> merge(String name) {
        return Map.of(existsByName(name), findByName(name));
    }


    @Find
    List<Person> age(@By("age") int age);

    @Find
    @OrderBy("name")
    List<Person> ageOrderName(@By("age") int age);

    @Find
    @OrderBy("name")
    @OrderBy(value = "id", descending = true)
    List<Person> ageOrderNameId(@By("age") int age);

    CursoredPage<Person> findByName(String name, PageRequest pageRequest);

    @Find
    CursoredPage<Person> findCursor(@By("name") String name, PageRequest pageRequest);

    @Query("select * from Person where name = @name")
    CursoredPage<Person> cursor(@Param("name") String name, PageRequest pageRequest);

    @Query("select * from Person where name = @name")
    Page<Person> offSet(@Param("name") String name, PageRequest pageRequest);

    @Find
    Page<Person> findOffSet(@By("name") String name, PageRequest pageRequest);

    @Find
    @OrderBy("name")
    Page<Person> findOffSet(@By("name") String name, PageRequest pageRequest, Sort<Person> sort);


    @Find
    @OrderBy("name")
    Page<Person> findOffSet(@By("name") String name, PageRequest pageRequest, Order<Person> order);

    @Find
    CompletionStage<Person> asyncPerson(@By("name") String name);

    @Find
    CompletionStage<Optional<Person>> asyncOptionalPerson(@By("name") String name);

    @Find
    CompletionStage<List<Person>> asyncPeople(@By("name") String name);

    @Find
    CompletionStage<Long> asyncLong(@By("name") String name);

    @Find
    CompletionStage<Boolean> asyncBoolean(@By("name") String name);

    @Find
    CompletableFuture<Person> futurePerson(@By("name") String name);

    @Find
    CompletableFuture<Optional<Person>> futureOptionalPerson(@By("name") String name);

    @Find
    CompletableFuture<List<Person>> futurePeople(@By("name") String name);

    @Find
    CompletableFuture<Long> futureLong(@By("name") String name);

    @Find
    CompletableFuture<Boolean> futureBoolean(@By("name") String name);

    @Insert
    CompletableFuture<Person> insertAsync(Person person);

}
