package by.university.fooddelivery.service;

import by.university.fooddelivery.config.ApplicationConfig;
import by.university.fooddelivery.model.Customer;
import by.university.fooddelivery.model.Dish;
import by.university.fooddelivery.model.Order;
import by.university.fooddelivery.repository.InMemoryOrderRepository;

import io.micrometer.prometheusmetrics.PrometheusConfig;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;

import java.math.BigDecimal;
import java.util.List;

import org.junit.Test;

import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class OrderMetricsTest {
    @Test
    public void exposesSuccessfulAndRejectedOrdersAsPrometheusCounters() {
        PrometheusMeterRegistry registry = new PrometheusMeterRegistry(
                PrometheusConfig.DEFAULT
        );

        try {
            ApplicationConfig config = new ApplicationConfig(
                    "test",
                    new BigDecimal("20.00"),
                    new BigDecimal("5.00")
            );

            OrderService service = new OrderService(
                    new InMemoryOrderRepository(),
                    registry,
                    config,
                    "unit-test-token"
            );

            Customer customer = new Customer(
                    1,
                    "Демо-клиент",
                    "+375291234567"
            );

            Order valid = new Order(
                    1,
                    customer,
                    List.of(
                            new Dish(1, "Обед", new BigDecimal("25.00"))
                    )
            );

            Order rejected = new Order(
                    2,
                    customer,
                    List.of(
                            new Dish(1, "Обед", new BigDecimal("12.00"))
                    )
            );

            assertTrue(
                    registry.scrape().contains(
                            "application_operations_total 0.0"
                    )
            );

            service.placeOrder(valid);

            assertThrows(
                    IllegalStateException.class,
                    () -> service.placeOrder(rejected)
            );

            String scrape = registry.scrape();

            assertTrue(
                    scrape.contains("application_operations_total 2.0")
            );
            assertTrue(
                    scrape.contains("application_operations_success_total 1.0")
            );
            assertTrue(
                    scrape.contains("application_operations_error_total 1.0")
            );
            assertTrue(
                    scrape.contains("food_delivery_orders_total 1.0")
            );
        } finally {
            registry.close();
        }
    }
}
