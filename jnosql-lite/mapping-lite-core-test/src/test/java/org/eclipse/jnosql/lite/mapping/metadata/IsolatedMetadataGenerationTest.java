/*
 *  Copyright (c) 2026 Otávio Santana and others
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
package org.eclipse.jnosql.lite.mapping.metadata;

import org.eclipse.jnosql.lite.mapping.MappingProcessor;
import org.eclipse.jnosql.lite.mapping.RepositoryMetadataProcessor;
import org.eclipse.jnosql.mapping.metadata.EntitiesMetadata;
import org.eclipse.jnosql.mapping.metadata.repository.RepositoriesMetadata;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Compiles small applications in isolation, so metadata generated for other test classes
 * cannot hide how the processors behave for a specific combination of entities and repositories.
 */
@DisplayName("Metadata generation in isolated compilations")
class IsolatedMetadataGenerationTest {

    private static final String PERSON = """
            package app;

            import jakarta.nosql.Column;
            import jakarta.nosql.Entity;
            import jakarta.nosql.Id;

            @Entity
            public record Person(@Id String id, @Column String name) {
            }
            """;

    private static final String PERSON_SUMMARY = """
            package app;

            import jakarta.nosql.Projection;

            @Projection(from = Person.class)
            public record PersonSummary(String name) {
            }
            """;

    private static final String PERSON_REPOSITORY = """
            package app;

            import jakarta.data.repository.CrudRepository;
            import jakarta.data.repository.Repository;

            @Repository
            public interface PersonRepository extends CrudRepository<Person, String> {
            }
            """;

    private static final String PERSON_SEARCH = """
            package app;

            import jakarta.data.repository.BasicRepository;
            import jakarta.data.repository.Repository;

            @Repository
            public interface PersonSearch extends BasicRepository<Person, String> {
            }
            """;

    @TempDir
    Path output;

    @Test
    @DisplayName("Should compile entities without repositories and expose empty repository metadata")
    void shouldCompileEntitiesWithoutRepositories() throws Exception {
        try (var app = compile(Map.of("app.Person", PERSON))) {
            assertThat(app.entities().get(app.type("app.Person"))).isNotNull();
            assertThat(app.repositories().get(app.type("app.Person"))).isEmpty();
        }
    }

    @Test
    @DisplayName("Should keep the repository metadata of a single repository")
    void shouldCompileSingleRepository() throws Exception {
        try (var app = compile(Map.of("app.Person", PERSON, "app.PersonRepository", PERSON_REPOSITORY))) {
            assertThat(app.entities().get(app.type("app.Person"))).isNotNull();
            assertThat(app.repositories().get(app.type("app.PersonRepository"))).isPresent();
        }
    }

    @Test
    @DisplayName("Should keep the repository metadata of multiple repositories")
    void shouldCompileMultipleRepositories() throws Exception {
        try (var app = compile(Map.of("app.Person", PERSON,
                "app.PersonRepository", PERSON_REPOSITORY,
                "app.PersonSearch", PERSON_SEARCH))) {
            assertThat(app.repositories().get(app.type("app.PersonRepository"))).isPresent();
            assertThat(app.repositories().get(app.type("app.PersonSearch"))).isPresent();
        }
    }

    @Test
    @DisplayName("Should keep projection metadata when there are no repositories")
    void shouldCompileProjectionWithoutRepositories() throws Exception {
        try (var app = compile(Map.of("app.Person", PERSON, "app.PersonSummary", PERSON_SUMMARY))) {
            assertThat(app.entities().projection(app.type("app.PersonSummary"))).isPresent();
            assertThat(app.repositories().get(app.type("app.Person"))).isEmpty();
        }
    }

    private CompiledApplication compile(Map<String, String> sources) throws IOException {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
        try (StandardJavaFileManager fileManager = compiler.getStandardFileManager(diagnostics, null, null)) {
            List<JavaFileObject> units = sources.entrySet().stream()
                    .<JavaFileObject>map(e -> new Source(e.getKey(), e.getValue()))
                    .toList();
            var task = compiler.getTask(null, fileManager, diagnostics,
                    List.of("-d", output.toString(), "-proc:full", "-classpath", isolatedClasspath()), null, units);
            task.setProcessors(List.of(new MappingProcessor(), new RepositoryMetadataProcessor()));
            boolean success = task.call();
            String errors = diagnostics.getDiagnostics().stream()
                    .filter(d -> d.getKind() == Diagnostic.Kind.ERROR)
                    .map(d -> d.getMessage(null))
                    .collect(Collectors.joining("\n"));
            assertThat(success).as("compilation errors: %s", errors).isTrue();
        }
        return new CompiledApplication(output);
    }

    // Excludes this module's own output, which already contains generated metadata.
    private static String isolatedClasspath() {
        return Arrays.stream(System.getProperty("java.class.path").split(File.pathSeparator))
                .filter(entry -> !entry.contains("mapping-lite-core-test"))
                .collect(Collectors.joining(File.pathSeparator));
    }

    private static final class Source extends SimpleJavaFileObject {

        private final String content;

        Source(String className, String content) {
            super(URI.create("string:///" + className.replace('.', '/') + Kind.SOURCE.extension), Kind.SOURCE);
            this.content = content;
        }

        @Override
        public CharSequence getCharContent(boolean ignoreEncodingErrors) {
            return content;
        }
    }

    private static final class CompiledApplication implements AutoCloseable {

        private final IsolatedClassLoader loader;

        CompiledApplication(Path output) throws IOException {
            this.loader = new IsolatedClassLoader(output);
        }

        Class<?> type(String name) throws ClassNotFoundException {
            return loader.loadClass(name);
        }

        EntitiesMetadata entities() throws ReflectiveOperationException {
            return (EntitiesMetadata) instance("org.eclipse.jnosql.lite.mapping.metadata.LiteEntitiesMetadata");
        }

        RepositoriesMetadata repositories() throws ReflectiveOperationException {
            return (RepositoriesMetadata) instance("org.eclipse.jnosql.lite.mapping.metadata.LiteRepositoriesMetadata");
        }

        private Object instance(String name) throws ReflectiveOperationException {
            return loader.loadClass(name).getField("INSTANCE").get(null);
        }

        @Override
        public void close() throws IOException {
            loader.close();
        }
    }

    // Prefers the freshly generated classes over the ones generated for this module.
    private static final class IsolatedClassLoader extends URLClassLoader {

        IsolatedClassLoader(Path output) throws IOException {
            super(new URL[]{output.toUri().toURL()}, IsolatedMetadataGenerationTest.class.getClassLoader());
        }

        @Override
        protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            if (name.startsWith("app.") || name.startsWith("org.eclipse.jnosql.lite.mapping.metadata.Lite")) {
                synchronized (getClassLoadingLock(name)) {
                    Class<?> loaded = findLoadedClass(name);
                    if (loaded == null) {
                        loaded = findClass(name);
                    }
                    return loaded;
                }
            }
            return super.loadClass(name, resolve);
        }
    }
}
