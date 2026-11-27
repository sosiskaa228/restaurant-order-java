package by.university.fooddelivery.service;

import by.university.fooddelivery.model.Order;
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

    public static final BigDecimal MIN_ORDER_AMOUNT = new BigDecimal("20.00");

    private final OrderRepository orderRepository;
    private final Counter operations;
    private final Counter successes;
    private final Counter errors;
    private final Counter createdOrders;

    public OrderService(OrderRepository orderRepository) {
        this(orderRepository, new SimpleMeterRegistry());
    }

    public OrderService(OrderRepository orderRepository, MeterRegistry registry) {
        this.orderRepository = Objects.requireNonNull(
                orderRepository,
                "Репозиторий заказов не должен быть null."
        );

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

        if (totalAmount.compareTo(MIN_ORDER_AMOUNT) < 0) {
            LOG.warn("Order total is below the minimum, id={}, total={}", order.getId(), totalAmount);
            throw new IllegalStateException(
                    "Невозможно оформить заказ. Минимальная сумма заказа: "
                            + MIN_ORDER_AMOUNT
                            + " BYN. Текущая сумма: "
                            + totalAmount
                            + " BYN."
            );
        }

        order.markCreated();
        return orderRepository.save(order);
    }
}
