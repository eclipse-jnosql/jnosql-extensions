/*
 *  Copyright (c) 2025 Otávio Santana and others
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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ServiceLoader;

import org.eclipse.jnosql.mapping.metadata.EntitiesMetadata;
import org.eclipse.jnosql.mapping.metadata.ClassScanner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * This module depends only on {@code mapping-lite-processor}, so its classpath is what a consumer receives
 * transitively from the processor.
 */
@DisplayName("A consumer of the Lite processor does not receive the reflection mapping")
class ReflectionFreeClasspathTest {

    @Test
    @DisplayName("jnosql-mapping-reflection classes are not on the classpath")
    void shouldNotResolveReflectionMapping() {
        assertThatThrownBy(() -> Class.forName("org.eclipse.jnosql.mapping.reflection.ReflectionClassScanner"))
                .isInstanceOf(ClassNotFoundException.class);
    }

    @Test
    @DisplayName("no reflection-based service provider is registered")
    void shouldNotRegisterReflectionServices() {
        assertThat(ServiceLoader.load(ClassScanner.class))
                .noneMatch(scanner -> scanner.getClass().getName().startsWith("org.eclipse.jnosql.mapping.reflection"));
    }

    @Test
    @DisplayName("the generated Lite metadata remains available")
    void shouldKeepLiteMetadata() {
        assertThat(new LiteEntitiesMetadata()).isInstanceOf(EntitiesMetadata.class);
    }
}
