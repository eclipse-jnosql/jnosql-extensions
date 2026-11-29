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
package org.eclipse.jnosql.rest.tests;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("RestPath and Jakarta REST Path routing")
class RestPathTest {

    private static final String RESTPATH = "org.eclipse.jnosql.rest.RestPath";
    private static final String JAKARTA = "jakarta.ws.rs.Path";

    private static final String ENTITY = """
            package demo;
            import jakarta.nosql.*;
            @Entity public class Item {
                @Id private Long id;
                @Column private String name;
                public Long getId() { return id; }
                public void setId(Long id) { this.id = id; }
                public String getName() { return name; }
                public void setName(String name) { this.name = name; }
            }
            """;

    private static CompilationHarness compile(Path directory, String repositoryAnnotation, String supertype,
                                                     String body) {
        return new CompilationHarness(directory).source("demo.Item", ENTITY).source("demo.ItemRepository", """
                package demo;
                import jakarta.data.page.*;
                import jakarta.data.repository.*;
                import org.eclipse.jnosql.rest.*;
                import java.util.*;
                @Repository
                %s
                public interface ItemRepository %s {
                    %s
                }
                """.formatted(repositoryAnnotation, supertype, body));
    }

    private static CompilationHarness all(Path directory, String body) {
        return compile(directory, "@RestRepository(path = \"/items\")", "", body);
    }

    private static CompilationHarness explicit(Path directory, String body) {
        return compile(directory, "@RestRepository(path = \"/items\", exposure = RestExposure.EXPLICIT)", "", body);
    }

    private static String method(String source, String name) {
        int end = source.indexOf(" " + name + "(");
        return source.substring(source.lastIndexOf("    /**", end), end);
    }

    @Nested
    @DisplayName("Equivalence")
    class Equivalence {

        @Test
        @DisplayName("Should generate the same resource for RestPath and Jakarta Path")
        void shouldGenerateTheSameResource(@TempDir Path directory) {
            var restPath = all(directory.resolve("a"), "@Find @" + RESTPATH + "(\"/by-name/{name}\") "
                    + "List<Item> findByName(String name);").compile();
            var jakarta = all(directory.resolve("b"), "@Find @" + JAKARTA + "(\"/by-name/{name}\") "
                    + "List<Item> findByName(String name);").compile();

            assertThat(restPath.errors()).isEmpty();
            assertThat(restPath.success()).isTrue();
            assertThat(restPath.source("ItemRepositoryResource")).contains("@Path(\"/by-name/{name}\")")
                    .isEqualTo(jakarta.source("ItemRepositoryResource"));
        }

        @Test
        @DisplayName("Should map RestPath(\"\") and Path(\"\") to the collection root")
        void shouldMapEmptyToRoot(@TempDir Path directory) {
            var restPath = all(directory.resolve("a"), "@Find @" + RESTPATH + "(\"\") "
                    + "Page<Item> findAll(PageRequest request);").compile();
            var jakarta = all(directory.resolve("b"), "@Find @" + JAKARTA + "(\"\") "
                    + "Page<Item> findAll(PageRequest request);").compile();

            assertThat(restPath.errors()).isEmpty();
            assertThat(restPath.source("ItemRepositoryResource")).isEqualTo(jakarta.source("ItemRepositoryResource"));
            assertThat(method(restPath.source("ItemRepositoryResource"), "findAll")).contains("@GET")
                    .doesNotContain("@Path");
        }

        @Test
        @DisplayName("Should keep the routing conventions when no annotation is declared")
        void shouldKeepConventions(@TempDir Path directory) {
            var result = all(directory, "@Find List<Item> findByName(String name);").compile();

            assertThat(result.errors()).isEmpty();
            assertThat(method(result.source("ItemRepositoryResource"), "findByName")).contains("@GET");
        }
    }

    @Nested
    @DisplayName("Explicit exposure")
    class ExplicitExposure {

        @Test
        @DisplayName("Should expose only the methods carrying either annotation under EXPLICIT")
        void shouldExposeEither(@TempDir Path directory) {
            var result = explicit(directory, """
                    @Find @RestPath("/a") List<Item> findByName(String name);
                    @Find @jakarta.ws.rs.Path("/b") List<Item> findByNameNot(String name);
                    @Find List<Item> findByNameLike(String name);
                    @Delete @RestPath("{id}") void deleteById(Long id);
                    """).compile();

            assertThat(result.errors()).isEmpty();
            var source = result.source("ItemRepositoryResource");
            assertThat(source).contains(" findByName(").contains(" findByNameNot(").contains(" deleteById(")
                    .doesNotContain(" findByNameLike(");
        }

        @Test
        @DisplayName("Should let NONE win over both annotations")
        void shouldLetNoneWin(@TempDir Path directory) {
            var result = compile(directory, "@RestRepository(path = \"/items\", exposure = RestExposure.NONE)", "", """
                    @Find @RestPath("/a") List<Item> findByName(String name);
                    @Find @jakarta.ws.rs.Path("/b") List<Item> findByNameNot(String name);
                    """).compile();

            assertThat(result.errors()).isEmpty();
            assertThat(result.generated("ItemRepositoryResource")).isFalse();
        }

        @Test
        @DisplayName("Should keep RestExclude above RestPath")
        void shouldKeepExclude(@TempDir Path directory) {
            var result = all(directory, "@RestExclude @Find @RestPath(\"/x\") List<Item> findByName(String name);")
                    .compile();

            assertThat(result.errors()).isEmpty();
            assertThat(result.generated("ItemRepositoryResource")).isFalse();
        }

        @Test
        @DisplayName("Should serve GET and DELETE on the same URI with different verbs")
        void shouldShareUriAcrossVerbs(@TempDir Path directory) {
            var result = explicit(directory, """
                    @Find @RestPath("{id}") Optional<Item> findById(Long id);
                    @Delete @RestPath("{id}") void deleteById(Long id);
                    """).compile();

            assertThat(result.errors()).isEmpty();
            assertThat(result.success()).isTrue();
            var source = result.source("ItemRepositoryResource");
            assertThat(method(source, "findById")).contains("@GET").contains("@Path(\"/{id}\")");
            assertThat(method(source, "deleteById")).contains("@DELETE").contains("@Path(\"/{id}\")");
        }
    }

    @Nested
    @DisplayName("Precedence")
    class Precedence {

        @Test
        @DisplayName("Should use RestPath when both annotations carry identical values")
        void shouldAcceptIdenticalValues(@TempDir Path directory) {
            var result = all(directory, "@Find @RestPath(\"/x\") @jakarta.ws.rs.Path(\"/x\") "
                    + "List<Item> findByName(String name);").compile();

            assertThat(result.errors()).isEmpty();
            assertThat(result.warnings()).noneMatch(warning -> warning.contains("Path"));
            assertThat(method(result.source("ItemRepositoryResource"), "findByName")).contains("@Path(\"/x\")");
        }

        @Test
        @DisplayName("Should use RestPath when the values differ, without errors or warnings")
        void shouldPreferRestPath(@TempDir Path directory) {
            var result = all(directory, "@Find @RestPath(\"/details/{id}\") @jakarta.ws.rs.Path(\"/{id}\") "
                    + "Optional<Item> findById(Long id);").compile();

            assertThat(result.errors()).isEmpty();
            assertThat(result.warnings()).noneMatch(warning -> warning.contains("Path"));
            assertThat(method(result.source("ItemRepositoryResource"), "findById"))
                    .contains("@Path(\"/details/{id}\")").doesNotContain("@Path(\"/{id}\")");
        }

        @Test
        @DisplayName("Should let an empty RestPath override a nonempty Jakarta Path")
        void shouldLetEmptyRestPathWin(@TempDir Path directory) {
            var result = all(directory, "@Find @RestPath(\"\") @jakarta.ws.rs.Path(\"/findAll\") "
                    + "Page<Item> findAll(PageRequest request);").compile();

            assertThat(result.errors()).isEmpty();
            assertThat(method(result.source("ItemRepositoryResource"), "findAll")).contains("@GET")
                    .doesNotContain("@Path").doesNotContain("/findAll");
        }

        @Test
        @DisplayName("Should let a nonempty RestPath override an empty Jakarta Path")
        void shouldLetNonEmptyRestPathWin(@TempDir Path directory) {
            var result = all(directory, "@Find @RestPath(\"/all\") @jakarta.ws.rs.Path(\"\") "
                    + "Page<Item> findAll(PageRequest request);").compile();

            assertThat(result.errors()).isEmpty();
            assertThat(method(result.source("ItemRepositoryResource"), "findAll")).contains("@Path(\"/all\")");
        }

        @Test
        @DisplayName("Should apply the precedence under EXPLICIT")
        void shouldApplyUnderExplicit(@TempDir Path directory) {
            var result = explicit(directory, "@Find @RestPath(\"/a\") @jakarta.ws.rs.Path(\"/b\") "
                    + "List<Item> findByName(String name);").compile();

            assertThat(result.errors()).isEmpty();
            assertThat(method(result.source("ItemRepositoryResource"), "findByName")).contains("@Path(\"/a\")")
                    .doesNotContain("/b");
        }
    }

    @Nested
    @DisplayName("Routing regressions")
    class Regressions {

        @Test
        @DisplayName("Should override an inherited operation redeclared with RestPath")
        void shouldOverrideInheritedOperation(@TempDir Path directory) {
            var result = compile(directory, "@RestRepository(path = \"/items\")", "extends CrudRepository<Item, Long>",
                    "@Override @RestPath(\"/by/{id}\") Optional<Item> findById(Long id);").compile();

            assertThat(result.errors()).isEmpty();
            assertThat(method(result.source("ItemRepositoryResource"), "findById")).contains("@Path(\"/by/{id}\")");
        }

        @Test
        @DisplayName("Should keep the inherited unbounded findAll unsupported")
        void shouldKeepFindAllProtected(@TempDir Path directory) {
            var result = compile(directory, "@RestRepository(path = \"/items\")", "extends BasicRepository<Item, Long>",
                    "").compile();

            assertThat(result.errors()).isEmpty();
            assertThat(result.source("ItemRepositoryResource")).doesNotContain("repository.findAll()");
        }

        @Test
        @DisplayName("Should report a route collision between the two annotations")
        void shouldDetectCollisions(@TempDir Path directory) {
            var result = all(directory, """
                    @Find @RestPath("/same") List<Item> findByName(String name);
                    @Find @jakarta.ws.rs.Path("/same") List<Item> findByNameNot(String name);
                    """).compile();

            assertThat(result.success()).isFalse();
            assertThat(result.errors()).anyMatch(error -> error.contains("Both"));
        }

        @Test
        @DisplayName("Should reject an invalid URI template in RestPath")
        void shouldRejectInvalidTemplate(@TempDir Path directory) {
            var result = all(directory, "@Find @RestPath(\"/{name\") List<Item> findByName(String name);").compile();

            assertThat(result.success()).isFalse();
            assertThat(result.errors()).anyMatch(error -> error.contains("not a valid URI template"));
        }

        @Test
        @DisplayName("Should name the selected annotation in the invalid template diagnostic")
        void shouldNameSelectedAnnotation(@TempDir Path directory) {
            var restPath = all(directory.resolve("a"), "@Find @RestPath(\"/{name\") @jakarta.ws.rs.Path(\"/ok\") "
                    + "List<Item> findByName(String name);").compile();
            var jakarta = all(directory.resolve("b"), "@Find @RestPath(\"/ok\") @jakarta.ws.rs.Path(\"/{name\") "
                    + "List<Item> findByName(String name);").compile();
            var only = all(directory.resolve("c"), "@Find @jakarta.ws.rs.Path(\"/{name\") "
                    + "List<Item> findByName(String name);").compile();

            assertThat(restPath.errors()).anyMatch(error -> error.contains("The @RestPath of findByName"));
            assertThat(jakarta.errors()).isEmpty();
            assertThat(only.errors()).anyMatch(error -> error.contains("The @Path of findByName"));
        }
    }

    @Nested
    @DisplayName("Resource scope")
    class Scope {

        @Test
        @DisplayName("Should generate an application-scoped resource with constructor injection")
        void shouldBeApplicationScoped(@TempDir Path directory) {
            var result = all(directory, "@Find List<Item> findByName(String name);").compile();

            var source = result.source("ItemRepositoryResource");
            assertThat(source).contains("import jakarta.enterprise.context.ApplicationScoped;")
                    .containsPattern("@ApplicationScoped\\s+public class ItemRepositoryResource")
                    .doesNotContain("RequestScoped").contains("@Inject").contains("private final ItemRepository");
            assertThat(source).doesNotContainPattern("private (?!final)[A-Za-z<>]+ [a-z]+;");
        }
    }
}
