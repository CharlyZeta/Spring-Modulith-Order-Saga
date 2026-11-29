package com.showcase.gateway;

import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

/** Stand-in for the order service: records the last request it got and answers 200. */
final class StubOrderService {

    record Received(String method, String path, String correlationId) {}

    private final HttpServer server;
    private final AtomicReference<Received> last = new AtomicReference<>();

    StubOrderService() {
        try {
            server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        server.createContext("/", exchange -> {
            last.set(new Received(exchange.getRequestMethod(), exchange.getRequestURI().getPath(),
                    exchange.getRequestHeaders().getFirst(CorrelationIdFilter.HEADER)));
            byte[] body = "{\"ok\":true}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            // Like the real service, echo the correlation id back
            String correlationId = exchange.getRequestHeaders().getFirst(CorrelationIdFilter.HEADER);
            if (correlationId != null) {
                exchange.getResponseHeaders().set(CorrelationIdFilter.HEADER, correlationId);
            }
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
    }

    String url() {
        return "http://localhost:" + server.getAddress().getPort();
    }

    Received last() {
        return last.get();
    }

    void reset() {
        last.set(null);
    }
}
