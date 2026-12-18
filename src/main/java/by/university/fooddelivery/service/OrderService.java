package by.university.fooddelivery.service;

import by.university.fooddelivery.config.ApplicationConfig;
import by.university.fooddelivery.model.Order;
import by.university.fooddelivery.model.OrderStatus;
import by.university.fooddelivery.repository.OrderRepository;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import java.math.BigDecimal;
import java.util.Objects;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class OrderService {
    private static final Logger LOG = LoggerFactory.getLogger(OrderService.class);

    private final OrderRepository orderRepository;
    private final ApplicationConfig config;
    private final String adminToken;

    private final Counter operations;
    private final Counter successes;
    private final Counter errors;
    private final Counter createdOrders;

    public OrderService(
            OrderRepository orderRepository,
            ApplicationConfig config,
            String adminToken
    ) {
        this(orderRepository, new SimpleMeterRegistry(), config, adminToken);
    }

    public OrderService(
            OrderRepository orderRepository,
            MeterRegistry registry,
            ApplicationConfig config,
            String adminToken
    ) {
        this.orderRepository = Objects.requireNonNull(
                orderRepository,
                "Репозиторий заказов не должен быть null."
        );
        this.config = Objects.requireNonNull(
                config,
                "Конфигурация обязательна."
        );

        if (adminToken == null || adminToken.isBlank()) {
            throw new IllegalArgumentException("Не задан ADMIN_PROMO_TOKEN");
        }

        this.adminToken = adminToken;

        operations = registry.counter("application.operations");
        successes = registry.counter("application.operations.success");
        errors = registry.counter("application.operations.error");
        createdOrders = registry.counter("food.delivery.orders");
    }

    public Order placeOrder(Order order) {
        operations.increment();

        Order savedOrder;

        try {
            savedOrder = validateAndSave(order);
        } catch (RuntimeException exception) {
            errors.increment();
            throw exception;
        }

        successes.increment();
        createdOrders.increment();

        LOG.info("Order placed successfully, id={}", savedOrder.getId());

        return savedOrder;
    }

    private Order validateAndSave(Order order) {
        if (order == null) {
            LOG.error("Order operation failed: order is null");
            throw new IllegalArgumentException("Заказ не должен быть null.");
        }

        LOG.info("Order request received, id={}", order.getId());

        BigDecimal totalAmount = order.calculateTotalAmount();

        if (totalAmount.compareTo(config.minOrderAmount()) < 0) {
            LOG.warn(
                    "Order total is below the minimum, id={}, total={}",
                    order.getId(),
                    totalAmount
            );

            throw new IllegalStateException(
                    "Невозможно оформить заказ. Минимальная сумма заказа: "
                            + config.minOrderAmount()
                            + " BYN. Текущая сумма: "
                            + totalAmount
                            + " BYN."
            );
        }

        order.markCreated();

        return orderRepository.save(order);
    }

    public BigDecimal calculatePayableAmount(Order order) {
        requireCreated(order);

        return order.calculateTotalAmount().add(config.deliveryCost());
    }

    public BigDecimal applyAdminPromo(Order order, String providedToken) {
        if (!adminToken.equals(providedToken)) {
            LOG.warn("Administrative promo rejected: invalid credentials");

            throw new SecurityException(
                    "Нет доступа к административному промокоду"
            );
        }

        requireCreated(order);

        LOG.info(
                "Administrative promo applied, order id={}",
                order.getId()
        );


        return order.calculateTotalAmount();
    }

    private void requireCreated(Order order) {
        if (order == null || order.getStatus() != OrderStatus.CREATED) {
            throw new IllegalStateException(
                    "Расчет доступен только для оформленного заказа"
            );
        }
    }
}
