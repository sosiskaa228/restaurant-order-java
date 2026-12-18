package by.university.fooddelivery.service;

import by.university.fooddelivery.config.ApplicationConfig;
import by.university.fooddelivery.model.Customer;
import by.university.fooddelivery.model.Dish;
import by.university.fooddelivery.model.Order;
import by.university.fooddelivery.model.OrderStatus;
import by.university.fooddelivery.repository.InMemoryOrderRepository;
import by.university.fooddelivery.repository.OrderRepository;

import java.math.BigDecimal;
import java.util.List;

import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class OrderServiceTest {
    private OrderRepository orderRepository;
    private OrderService orderService;
    private Customer customer;

    @Before
    public void setUp() {
        orderRepository = new InMemoryOrderRepository();

        ApplicationConfig config = new ApplicationConfig(
                "test",
                new BigDecimal("20.00"),
                new BigDecimal("5.00")
        );

        orderService = new OrderService(
                orderRepository,
                config,
                "unit-test-token"
        );

        customer = new Customer(
                1,
                "Иван Иванов",
                "+375291234567"
        );
    }

    @Test
    public void placeOrderSucceedsWhenAmountAboveMinimum() {
        Order order = new Order(
                1,
                customer,
                List.of(
                        new Dish(1, "Пицца", new BigDecimal("18.50")),
                        new Dish(2, "Кола", new BigDecimal("3.00"))
                )
        );

        Order savedOrder = orderService.placeOrder(order);

        assertSame(order, savedOrder);
        assertEquals(OrderStatus.CREATED, savedOrder.getStatus());
        assertEquals(
                new BigDecimal("21.50"),
                savedOrder.calculateTotalAmount()
        );
        assertTrue(orderRepository.findById(1).isPresent());
    }

    @Test
    public void placeOrderFailsWhenOrderIsNull() {
        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> orderService.placeOrder(null)
        );

        assertTrue(exception.getMessage().contains("null"));
        assertTrue(orderRepository.findAll().isEmpty());
    }

    @Test
    public void placeOrderFailsWhenAmountBelowMinimum() {
        Order order = new Order(
                3,
                customer,
                List.of(
                        new Dish(4, "Кофе", new BigDecimal("4.50")),
                        new Dish(5, "Десерт", new BigDecimal("8.00"))
                )
        );

        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> orderService.placeOrder(order)
        );

        assertTrue(exception.getMessage().contains("20.00"));
        assertEquals(OrderStatus.NEW, order.getStatus());
        assertTrue(orderRepository.findById(3).isEmpty());
    }

    @Test
    public void placeOrderCalculatesTotalAmountForSeveralDishes() {
        Order order = new Order(
                10,
                customer,
                List.of(
                        new Dish(11, "Пицца", new BigDecimal("16.00")),
                        new Dish(12, "Салат", new BigDecimal("9.50")),
                        new Dish(13, "Сок", new BigDecimal("4.50"))
                )
        );

        Order savedOrder = orderService.placeOrder(order);

        assertSame(order, savedOrder);
        assertEquals(OrderStatus.CREATED, savedOrder.getStatus());
        assertEquals(
                new BigDecimal("30.00"),
                savedOrder.calculateTotalAmount()
        );
        assertEquals(
                new BigDecimal("35.00"),
                orderService.calculatePayableAmount(savedOrder)
        );
        assertTrue(orderRepository.findById(10).isPresent());
        assertEquals(1, orderRepository.findAll().size());
    }

    @Test
    public void acceptsOrderExactlyAtMinimum() {
        Order order = createOrder(20, "20.00");

        orderService.placeOrder(order);

        assertEquals(OrderStatus.CREATED, order.getStatus());
        assertEquals(
                new BigDecimal("25.00"),
                orderService.calculatePayableAmount(order)
        );
    }

    @Test
    public void deliveryDoesNotHelpReachMinimum() {
        Order order = createOrder(21, "18.00");

        assertThrows(
                IllegalStateException.class,
                () -> orderService.placeOrder(order)
        );

        assertEquals(OrderStatus.NEW, order.getStatus());
        assertTrue(orderRepository.findById(21).isEmpty());
    }

    @Test
    public void calculatesAmountWithDelivery() {
        Order order = createOrder(30, "25.00");

        orderService.placeOrder(order);

        assertEquals(
                new BigDecimal("30.00"),
                orderService.calculatePayableAmount(order)
        );
    }

    @Test
    public void administrativePromoMakesDeliveryFree() {
        Order order = createOrder(31, "25.00");

        orderService.placeOrder(order);

        assertEquals(
                new BigDecimal("25.00"),
                orderService.applyAdminPromo(order, "unit-test-token")
        );
    }

    @Test
    public void rejectsAdministrativePromoWithWrongToken() {
        Order order = createOrder(32, "25.00");

        orderService.placeOrder(order);

        assertThrows(
                SecurityException.class,
                () -> orderService.applyAdminPromo(order, "wrong-token")
        );
    }

    @Test
    public void rejectsCalculationForUnplacedOrder() {
        Order order = createOrder(33, "25.00");

        assertThrows(
                IllegalStateException.class,
                () -> orderService.calculatePayableAmount(order)
        );
    }

    @Test
    public void usesInjectedConfiguration() {
        ApplicationConfig devConfig = new ApplicationConfig(
                "dev",
                new BigDecimal("10.00"),
                new BigDecimal("2.00")
        );

        OrderService devService = new OrderService(
                orderRepository,
                devConfig,
                "unit-test-token"
        );

        Order order = createOrder(40, "15.00");

        devService.placeOrder(order);

        assertEquals(
                new BigDecimal("17.00"),
                devService.calculatePayableAmount(order)
        );
    }

    @Test
    public void rejectsMissingAdminToken() {
        ApplicationConfig config = new ApplicationConfig(
                "test",
                new BigDecimal("20.00"),
                new BigDecimal("5.00")
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> new OrderService(orderRepository, config, null)
        );
    }

    private Order createOrder(long id, String amount) {
        return new Order(
                id,
                customer,
                List.of(
                        new Dish(1, "Обед", new BigDecimal(amount))
                )
        );
    }
}
