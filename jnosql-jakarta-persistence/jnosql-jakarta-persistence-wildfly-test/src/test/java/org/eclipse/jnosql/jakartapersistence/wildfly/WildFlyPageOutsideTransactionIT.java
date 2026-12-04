/*
 *  Copyright (c) 2026 Contributors to the Eclipse Foundation
 *   All rights reserved. This program and the accompanying materials
 *   are made available under the terms of the Eclipse Public License 2.0
 *   and Apache License v2.0 which accompanies this distribution.
 *   The Eclipse Public License is available at https://www.eclipse.org/legal/epl-2.0
 *   and the Apache License v2.0 is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 *   You may elect to redistribute this code under either of these licenses.
 */
package org.eclipse.jnosql.jakartapersistence.wildfly;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Runs the {@code @Transactional} repository page scenarios of
 * <a href="https://github.com/eclipse-ee4j/glassfish/issues/25941">GlassFish #25941</a> on a real WildFly, so
 * that the transaction-token detection of the driver is verified against WildFly's CDI and transaction manager
 * as well. The driver is bundled into the application, not the server.
 */
class WildFlyPageOutsideTransactionIT {

    private static final String APP = "jnosql-transactional-page-tx";

    private static Path wildflyHome;
    private static int httpPort;
    private static Process server;
    // HTTP/1.1: Java's HttpClient default (HTTP/2 with h2c upgrade) can stall against the server under test
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(java.time.Duration.ofSeconds(10))
            .build();

    @BeforeAll
    static void startWildFly() throws Exception {
        wildflyHome = Path.of(System.getProperty("wildfly.home")).toAbsolutePath();
        int offset = Integer.getInteger("wildfly.port.offset", 20000);
        httpPort = 8080 + offset;

        Path deploymentsDir = wildflyHome.resolve("standalone/deployments");
        Files.createDirectories(deploymentsDir);
        Path deployedWar = deploymentsDir.resolve(APP + ".war");
        Files.deleteIfExists(deployedWar);
        for (String marker : new String[]{".deployed", ".failed", ".isdeploying", ".isundeploying", ".undeployed"}) {
            Files.deleteIfExists(deploymentsDir.resolve(APP + ".war" + marker));
        }
        Files.copy(Path.of(System.getProperty("war.file")).toAbsolutePath(), deployedWar);

        Path logFile = Path.of("target", "wildfly.log").toAbsolutePath();
        Files.deleteIfExists(logFile);
        List<String> command = new ArrayList<>(List.of(
                script("standalone").toString(),
                "-Djboss.socket.binding.port-offset=" + offset,
                "-Djboss.bind.address=127.0.0.1",
                "-Djboss.bind.address.management=127.0.0.1"));
        server = new ProcessBuilder(command)
                .redirectOutput(logFile.toFile())
                .redirectErrorStream(true)
                .start();
        // The auto-deploy marker proves both the boot and the application start (a JPA failure would leave .failed)
        waitUntilBootAndDeploy(logFile, deploymentsDir.resolve(APP + ".war.deployed"), 300);
    }

    @AfterAll
    static void stopWildFly() throws Exception {
        if (server == null) {
            return;
        }
        server.descendants().forEach(h -> h.destroyForcibly());
        server.destroyForcibly();
        server.waitFor(2, TimeUnit.MINUTES);
    }

    @Test
    @DisplayName("Page from a @Transactional repository interface is usable after the method's transaction ends")
    void pageFromInterfaceTransactionalRepository() throws Exception {
        assertOk("page-interface-transactional", "content=1 total=1 first=700");
    }

    @Test
    @DisplayName("Page from a @Transactional repository read inside the caller transaction")
    void pageInsideCallerTransaction() throws Exception {
        assertOk("page-interface-transactional-inside-caller-tx", "content=1 total=1 first=710");
    }

    @Test
    @DisplayName("Page from a @Transactional(REQUIRES_NEW) repository method stays usable after the caller commits")
    void pageFromRequiresNewMethod() throws Exception {
        assertOk("page-method-requires-new-inside-caller-tx", "content=1 total=1 first=720");
    }

    @Test
    @DisplayName("Page from a repository method without @Transactional (regression)")
    void pageFromPlainRepository() throws Exception {
        assertOk("page-plain-no-annotation", "content=1 total=1 first=730");
    }

    private static void assertOk(String scenario, String expected) throws Exception {
        HttpResponse<String> response = HTTP.send(HttpRequest.newBuilder(
                URI.create("http://127.0.0.1:" + httpPort + "/" + APP + "/scenario?name=" + scenario))
                .timeout(java.time.Duration.ofMinutes(2)).build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(200, response.statusCode(), "Scenario " + scenario + " failed:\n" + response.body());
        assertTrue(response.body().contains(expected), "Scenario " + scenario + " returned: " + response.body());
    }

    /**
     * Waits until the server finishes booting and the deployment is active: the auto-deploy scanner creates the
     * {@code <archive>.deployed} marker once the application started; {@code <archive>.failed} means a deployment
     * error, which is then reported with the server log tail.
     */
    private static void waitUntilBootAndDeploy(Path logFile, Path deployedMarker, int timeoutSeconds)
            throws InterruptedException, IOException {
        Path failedMarker = deployedMarker.resolveSibling(deployedMarker.getFileName() + ".failed");
        long deadline = System.currentTimeMillis() + timeoutSeconds * 1000L;
        while (System.currentTimeMillis() < deadline) {
            if (Files.exists(failedMarker)) {
                throw new IllegalStateException("Deployment failed, server log tail:\n" + tail(logFile, 80));
            }
            if (Files.exists(deployedMarker)
                    && Files.exists(logFile)
                    && Files.readString(logFile, StandardCharsets.UTF_8).contains("WFLYSRV0025")) {
                return;
            }
            TimeUnit.SECONDS.sleep(3);
        }
        throw new IllegalStateException("WildFly did not boot and deploy within " + timeoutSeconds + "s, log tail:\n"
                + tail(logFile, 80));
    }

    private static String tail(Path logFile, int lines) throws IOException {
        if (!Files.exists(logFile)) {
            return "(no log)";
        }
        List<String> all = Files.readAllLines(logFile, StandardCharsets.UTF_8);
        return String.join("\n", all.subList(Math.max(0, all.size() - lines), all.size()));
    }

    private static Path script(String name) {
        String extension = System.getProperty("os.name", "").toLowerCase().contains("win") ? ".bat" : ".sh";
        return wildflyHome.resolve("bin").resolve(name + extension);
    }
}
