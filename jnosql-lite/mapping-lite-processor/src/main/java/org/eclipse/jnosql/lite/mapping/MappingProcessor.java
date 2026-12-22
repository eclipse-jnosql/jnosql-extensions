/*
 *  Copyright (c) 2020 Otávio Santana and others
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
package org.eclipse.jnosql.lite.mapping;

import com.github.mustachejava.DefaultMustacheFactory;
import com.github.mustachejava.Mustache;
import com.github.mustachejava.MustacheFactory;
import org.eclipse.jnosql.lite.mapping.entity.EntitiesMetadataModel;
import org.eclipse.jnosql.lite.mapping.processing.MappingResult;
import org.eclipse.jnosql.lite.mapping.processing.MetadataAppender;
import org.eclipse.jnosql.lite.mapping.repository.metadata.RepositoriesMetadataModel;

import javax.annotation.processing.AbstractProcessor;
import javax.annotation.processing.Filer;
import javax.annotation.processing.RoundEnvironment;
import javax.annotation.processing.SupportedAnnotationTypes;
import javax.annotation.processing.SupportedSourceVersion;
import javax.lang.model.SourceVersion;
import javax.lang.model.element.TypeElement;
import javax.lang.model.util.Elements;
import javax.tools.Diagnostic;
import javax.tools.FileObject;
import javax.tools.JavaFileObject;
import javax.tools.StandardLocation;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.io.Writer;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;

/**
 * Processes Jakarta NoSQL entities, embeddables, mapped superclasses, and
 * projections to generate their reflection-free mapping metadata.
 *
 * <p>The processor also generates the aggregated entity metadata and registers
 * the runtime metadata services required by JNoSQL Lite.</p>
 */
@SupportedAnnotationTypes({"jakarta.nosql.Entity",
        "jakarta.nosql.Embeddable",
        "jakarta.nosql.MappedSuperclass",
        "jakarta.nosql.Projection"})
@SupportedSourceVersion(SourceVersion.RELEASE_21)
public class MappingProcessor extends AbstractProcessor {

    private static final Logger LOGGER = Logger.getLogger(MappingProcessor.class.getName());
    private static final String TEMPLATE = "entities_metadata.mustache";
    private static final String REPOSITORIES_TEMPLATE = "repositories_metadata.mustache";
    private static final String REPOSITORY_ANNOTATION = "jakarta.data.repository.Repository";

    private static final Map<String, String> SPI_FILES = Map.of(
            "org.eclipse.jnosql.mapping.metadata.EntitiesMetadata",
            "org.eclipse.jnosql.lite.mapping.metadata.LiteEntitiesMetadata",
            "org.eclipse.jnosql.mapping.metadata.ClassConverter",
            "org.eclipse.jnosql.lite.mapping.metadata.LiteClassConverter",
            "org.eclipse.jnosql.mapping.metadata.ClassScanner",
            "org.eclipse.jnosql.lite.mapping.metadata.LiteClassScanner",
            "org.eclipse.jnosql.mapping.metadata.ConstructorBuilderSupplier",
            "org.eclipse.jnosql.lite.mapping.metadata.LiteConstructorBuilderSupplier",
            "org.eclipse.jnosql.mapping.metadata.ProjectionBuilderSupplier",
            "org.eclipse.jnosql.lite.mapping.metadata.LiteProjectorConstructorBuilderSupplier");

    private final Mustache template;

    private final Mustache repositoriesTemplate;

    public MappingProcessor() {
        MustacheFactory factory = new DefaultMustacheFactory();
        this.template = factory.compile(TEMPLATE);
        this.repositoriesTemplate = factory.compile(REPOSITORIES_TEMPLATE);
    }

    @Override
    public boolean process(Set<? extends TypeElement> annotations,
                           RoundEnvironment roundEnv) {

        final List<MappingResult> mappingResults = new ArrayList<>();
        final List<String> references = new ArrayList<>();
        for (TypeElement annotation : annotations) {
            roundEnv.getElementsAnnotatedWith(annotation)
                    .stream()
                    .filter(e -> !references.contains(e.toString()))
                    .peek(e -> references.add(e.toString()))
                    .map(e -> new MappingIntrospector(e, processingEnv))
                    .map(MappingIntrospector::get)
                    .filter(MappingResult::isNotEmpty)
                    .forEach(mappingResults::add);
        }

        try {
            if (!mappingResults.isEmpty()) {
                createEntitiesMetadata(mappingResults);
                createEmptyRepositoriesMetadataIfAbsent(roundEnv);

                LOGGER.info("Appending the metadata interfaces");
                createResources();
                MetadataAppender.append(processingEnv);
            }

        } catch (IOException | URISyntaxException exception) {
            error(exception);
        }
        return false;
    }

    private void createEntitiesMetadata(List<MappingResult> entities) throws IOException {
        LOGGER.info("Creating the default EntitiesMetadata class");
        EntitiesMetadataModel metadata = new EntitiesMetadataModel(entities);
        Filer filer = processingEnv.getFiler();
        JavaFileObject fileObject = filer.createSourceFile(metadata.getQualified());
        try (Writer writer = fileObject.openWriter()) {
            template.execute(writer, metadata);
        }
    }

    /**
     * {@code LiteEntitiesMetadata} and the repository producers depend on {@code LiteRepositoriesMetadata}, which
     * {@link RepositoryMetadataProcessor} only generates when the application declares a repository. Applications
     * that use only the template API get an empty implementation instead.
     */
    private void createEmptyRepositoriesMetadataIfAbsent(RoundEnvironment roundEnv) throws IOException {
        RepositoriesMetadataModel metadata = new RepositoriesMetadataModel(List.of());
        Elements elements = processingEnv.getElementUtils();
        if (elements.getTypeElement(metadata.getQualified()) != null || hasRepositories(roundEnv)) {
            return;
        }
        LOGGER.info("No repository found, creating an empty RepositoriesMetadata class");
        Filer filer = processingEnv.getFiler();
        JavaFileObject fileObject = filer.createSourceFile(metadata.getQualified());
        try (Writer writer = fileObject.openWriter()) {
            repositoriesTemplate.execute(writer, metadata);
        }
    }

    private boolean hasRepositories(RoundEnvironment roundEnv) {
        TypeElement repository = processingEnv.getElementUtils().getTypeElement(REPOSITORY_ANNOTATION);
        return repository != null && !roundEnv.getElementsAnnotatedWith(repository).isEmpty();
    }

    private void createResources() throws IOException {
        LOGGER.info("Creating the SPI files, total: " + SPI_FILES.size());
        for (Map.Entry<String, String> entry : SPI_FILES.entrySet()) {
            createResource(entry.getKey(), entry.getValue());
        }

    }

    private void createResource(String reference, String implementation) throws IOException {
        Filer filer = processingEnv.getFiler();
        FileObject file = filer.createResource(StandardLocation.CLASS_OUTPUT, "",
                "META-INF/services/" + reference);
        PrintWriter pw = new PrintWriter(new OutputStreamWriter(file.openOutputStream(), StandardCharsets.UTF_8));
        pw.println(implementation);
        pw.close();
    }


    private void error(Exception exception) {
        processingEnv.getMessager().printMessage(Diagnostic.Kind.ERROR, "failed to write extension file: "
                + exception.getMessage());
    }
}
