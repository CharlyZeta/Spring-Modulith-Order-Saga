package com.showcase.gateway;

import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Stand-in for the order service: records the last request it got and answers 200, except for
 * {@code /api/orders/slow} (sleeps 3s), {@code /api/orders/flaky} (503 once, then 200) and
 * {@code /api/orders/down} (always 503) and {@code /api/orders/bug} (always 500).
 */
final class StubOrderService {

    record Received(String method, String path, String correlationId) {}

    private final HttpServer server;
    private final AtomicReference<Received> last = new AtomicReference<>();
    private final Map<String, AtomicInteger> hits = new ConcurrentHashMap<>();

    StubOrderService() {
        try {
            server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        server.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            int hit = hits.computeIfAbsent(path, p -> new AtomicInteger()).incrementAndGet();
            last.set(new Received(exchange.getRequestMethod(), path,
                    exchange.getRequestHeaders().getFirst(CorrelationIdFilter.HEADER)));
            if (path.equals("/api/orders/slow")) {
                sleep();
            }
            if (path.equals("/api/orders/bug")) {
                exchange.sendResponseHeaders(500, -1);
                exchange.close();
                return;
            }
            if (path.equals("/api/orders/down") || (path.equals("/api/orders/flaky") && hit == 1)) {
                exchange.sendResponseHeaders(503, -1);
                exchange.close();
                return;
            }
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
        server.setExecutor(Executors.newCachedThreadPool()); // a slow request must not block the others
        server.start();
    }

    private static void sleep() {
        try {
            Thread.sleep(3000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    int hits(String path) {
        AtomicInteger count = hits.get(path);
        return count == null ? 0 : count.get();
    }

    String url() {
        return "http://localhost:" + server.getAddress().getPort();
    }

    Received last() {
        return last.get();
    }

    void reset() {
        last.set(null);
        hits.clear();
    }
}
