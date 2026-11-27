package by.university.fooddelivery;

import by.university.fooddelivery.model.Customer;
import by.university.fooddelivery.model.Dish;
import by.university.fooddelivery.model.Order;
import by.university.fooddelivery.repository.InMemoryOrderRepository;
import by.university.fooddelivery.service.OrderService;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.micrometer.prometheusmetrics.PrometheusConfig;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;

final class MonitoringServer {
    private static final int PORT = 8081;
    private static final Customer DEMO_CUSTOMER = new Customer(1, "Демо-клиент", "+375291234567");

    private final OrderService orderService;
    private int nextOrderId = 1;

    private MonitoringServer(PrometheusMeterRegistry registry) {
        orderService = new OrderService(new InMemoryOrderRepository(), registry);
    }

    static void start() throws IOException {
        String bindAddress = System.getProperty("metrics.bind", "0.0.0.0");
        int port = Integer.getInteger("metrics.port", PORT);
        HttpServer server = HttpServer.create(new InetSocketAddress(bindAddress, port), 0);
        PrometheusMeterRegistry registry = new PrometheusMeterRegistry(PrometheusConfig.DEFAULT);
        MonitoringServer demo = new MonitoringServer(registry);
        server.createContext("/metrics", exchange -> {
            if (accept(exchange, "/metrics", "GET")) {
                respond(exchange, 200, "text/plain; version=0.0.4; charset=utf-8", registry.scrape());
            }
        });
        server.createContext("/demo/orders/success", exchange ->
                demo.placeOrder(exchange, "/demo/orders/success", new BigDecimal("25.00")));
        server.createContext("/demo/orders/error", exchange ->
                demo.placeOrder(exchange, "/demo/orders/error", new BigDecimal("12.00")));
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            server.stop(0);
            registry.close();
        }));
        server.start();
        System.out.println("Метрики: http://localhost:" + server.getAddress().getPort() + "/metrics");
    }

    private void placeOrder(HttpExchange exchange, String path, BigDecimal amount) throws IOException {
        if (!accept(exchange, path, "POST")) {
            return;
        }
        if (!exchange.getRemoteAddress().getAddress().isLoopbackAddress()) {
            respond(exchange, 403, "text/plain; charset=utf-8", "Демо доступно локально.\n");
            return;
        }
        Order order = new Order(nextOrderId++, DEMO_CUSTOMER, List.of(new Dish(1, "Обед", amount)));
        try {
            orderService.placeOrder(order);
        } catch (IllegalStateException exception) {
            respond(exchange, 422, "text/plain; charset=utf-8", exception.getMessage() + "\n");
            return;
        }
        respond(exchange, 201, "text/plain; charset=utf-8", "Заказ оформлен. ID: " + order.getId() + "\n");
    }

    private static boolean accept(HttpExchange exchange, String path, String method) throws IOException {
        if (!path.equals(exchange.getRequestURI().getPath())) {
            respond(exchange, 404, "text/plain; charset=utf-8", "Not found\n");
            return false;
        }
        if (!method.equals(exchange.getRequestMethod())) {
            exchange.getResponseHeaders().set("Allow", method);
            respond(exchange, 405, "text/plain; charset=utf-8", "Method not allowed\n");
            return false;
        }
        return true;
    }

    private static void respond(HttpExchange exchange, int status, String contentType, String body)
            throws IOException {
        try (exchange) {
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", contentType);
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
        }
    }
}
