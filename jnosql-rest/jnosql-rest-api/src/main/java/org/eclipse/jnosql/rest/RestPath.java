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
package org.eclipse.jnosql.rest;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Overrides the path of the endpoint generated for a repository method, and explicitly selects the method for
 * exposure under {@link RestExposure#EXPLICIT}.
 *
 * <p>The value is relative to {@link RestRepository#path()} and may contain URI template variables bound to the
 * method parameters, such as {@code "{id}"}. {@code @RestPath("")} explicitly maps the method to the collection
 * root.</p>
 *
 * <p>This annotation is compile-time metadata for the JNoSQL REST processor. It is not a Jakarta REST runtime
 * annotation, so a Jakarta REST implementation does not mistake the repository method for a resource method or
 * subresource locator. The generated resource continues to use the standard {@code jakarta.ws.rs.Path}.</p>
 *
 * <p>{@code jakarta.ws.rs.Path} on a repository method remains fully supported and behaves the same way. When
 * both annotations are present, {@code @RestPath} takes precedence, even when its value is empty. The Jakarta REST
 * annotation stays on the compiled repository interface, so using both does not avoid its runtime discovery.</p>
 *
 * <pre>{@code
 * @Repository
 * @RestRepository(path = "/beers", exposure = RestExposure.EXPLICIT)
 * public interface BeerRepository {
 *
 *     @RestPath("{id}")
 *     Optional<Beer> findById(int id);
 *
 *     @Find
 *     @RestPath("")
 *     Page<Beer> findAll(PageRequest request);
 * }
 * }</pre>
 *
 * @see RestRepository
 * @see RestExposure
 */
@Documented
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.CLASS)
public @interface RestPath {

    /**
     * The path of the endpoint, relative to the repository path.
     *
     * @return the path template; an empty value selects the collection root
     */
    String value();
}
