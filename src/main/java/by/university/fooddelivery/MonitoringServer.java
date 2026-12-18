package by.university.fooddelivery;

import by.university.fooddelivery.config.ApplicationConfig;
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
    private static final Customer DEMO_CUSTOMER = new Customer(
            1,
            "Демо-клиент",
            "+375291234567"
    );

    private final PrometheusMeterRegistry registry =
            new PrometheusMeterRegistry(PrometheusConfig.DEFAULT);

    private final OrderService orders;

    private int nextOrderId = 1;

    private MonitoringServer(ApplicationConfig config, String token) {
        orders = new OrderService(
                new InMemoryOrderRepository(),
                registry,
                config,
                token
        );
    }

    static MonitoringServer start() throws IOException {
        ApplicationConfig config = ApplicationConfig.loadSelected();

        MonitoringServer monitoring = new MonitoringServer(
                config,
                System.getenv("ADMIN_PROMO_TOKEN")
        );

        String address = System.getProperty("metrics.bind", "0.0.0.0");
        int port = Integer.getInteger("metrics.port", 8081);

        HttpServer server = HttpServer.create(
                new InetSocketAddress(address, port),
                0
        );

        server.createContext("/", monitoring::handle);

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            server.stop(0);
            monitoring.registry.close();
        }));

        server.start();

        System.out.println(
                "Окружение мониторинга: " + config.environment()
        );
        System.out.println(
                "Метрики: http://localhost:"
                        + server.getAddress().getPort()
                        + "/metrics"
        );

        return monitoring;
    }

    private void handle(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        boolean metrics = path.equals("/metrics");

        String price = switch (path) {
            case "/demo/orders/success" -> "25.00";
            case "/demo/orders/error" -> "12.00";
            default -> null;
        };

        String method = metrics ? "GET" : "POST";

        if (!metrics && price == null) {
            reply(exchange, 404, "Not found");
        } else if (!method.equals(exchange.getRequestMethod())) {
            exchange.getResponseHeaders().set("Allow", method);
            reply(exchange, 405, "Method not allowed");
        } else if (metrics) {
            exchange.getResponseHeaders().set(
                    "Content-Type",
                    "text/plain; version=0.0.4; charset=utf-8"
            );
            reply(exchange, 200, registry.scrape());
        } else if (exchange.getRemoteAddress().getAddress().isLoopbackAddress()) {
            placeDemoOrder(exchange, new BigDecimal(price));
        } else {
            reply(exchange, 403, "Демо доступно локально.");
        }
    }

    private void placeDemoOrder(
            HttpExchange exchange,
            BigDecimal price
    ) throws IOException {
        Order order;

        try {
            order = submitDemoOrder(price);
        } catch (IllegalStateException exception) {
            reply(exchange, 422, exception.getMessage());
            return;
        }

        reply(
                exchange,
                201,
                "Заказ оформлен. ID: "
                        + order.getId()
                        + ". Итого с доставкой: "
                        + orders.calculatePayableAmount(order)
        );
    }

    synchronized Order submitDemoOrder(BigDecimal price) {
        Order order = new Order(
                nextOrderId++,
                DEMO_CUSTOMER,
                List.of(new Dish(1, "Обед", price))
        );

        return orders.placeOrder(order);
    }

    private static void reply(
            HttpExchange exchange,
            int status,
            String text
    ) throws IOException {
        try (exchange) {
            byte[] bytes = text.getBytes(StandardCharsets.UTF_8);

            exchange.getResponseHeaders().putIfAbsent(
                    "Content-Type",
                    List.of("text/plain; charset=utf-8")
            );

            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
        }
    }
}
