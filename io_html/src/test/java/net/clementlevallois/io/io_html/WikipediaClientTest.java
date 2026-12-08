/*
 * Copyright Clement Levallois 2021-2023
 * SPDX-License-Identifier: MIT
 */
package net.clementlevallois.io.io_html;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

class WikipediaClientTest {

    private final AtomicInteger requests = new AtomicInteger();
    private final AtomicReference<String> query = new AtomicReference<>();
    private HttpServer server;
    private WikipediaClient client;
    private volatile int status = 200;
    private volatile String body;

    @BeforeEach
    void startFixture() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/w/api.php", exchange -> {
            try (exchange) {
                requests.incrementAndGet();
                query.set(exchange.getRequestURI().getQuery());
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(status, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        server.start();
        client = new WikipediaClient("http://127.0.0.1:" + server.getAddress().getPort() + "/w/api.php");
    }

    @AfterEach
    void stopFixture() {
        server.stop(0);
    }

    @Test
    void fetchesAndCachesIntro() throws Exception {
        body = """
                {"query":{"pages":{"42":{"extract":"Fixture introduction."}}}}
                """;
        assertThat(client.getPageIntro("Café", "fr")).isEqualTo("Fixture introduction.");
        assertThat(query.get()).contains("prop=extracts", "titles=Café", "exintro");
        assertThat(client.getPageIntro("Café", "fr")).isEqualTo("Fixture introduction.");
        assertThat(requests.get()).isEqualTo(1);
    }

    @Test
    void retriesBacklinksAfterTemporaryFailure() throws Exception {
        status = 503;
        body = "";
        assertThat(client.getBacklinks("Example", "en")).isEmpty();
        status = 200;
        body = """
                {"query":{"backlinks":[{"title":"Another article"}]}}
                """;
        assertThat(client.getBacklinks("Example", "en")).containsExactly("Another article");
        assertThat(query.get()).contains("list=backlinks", "bltitle=Example");
        assertThat(client.getBacklinks("Example", "en")).containsExactly("Another article");
        assertThat(requests.get()).isEqualTo(2);
    }

    @Test
    void languageMustBeASingleDomainLabel() {
        assertThrows(IllegalArgumentException.class, () -> client.search("Example", "invalid.code", 1));
        assertThat(requests.get()).isZero();
    }
}
