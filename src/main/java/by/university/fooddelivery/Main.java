package by.university.fooddelivery;

import by.university.fooddelivery.config.ApplicationConfig;
import by.university.fooddelivery.model.Customer;
import by.university.fooddelivery.model.Dish;
import by.university.fooddelivery.model.Order;
import by.university.fooddelivery.repository.InMemoryOrderRepository;
import by.university.fooddelivery.repository.OrderRepository;
import by.university.fooddelivery.service.OrderService;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.util.List;
import java.util.Properties;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class Main {
    private static final Logger LOG = LoggerFactory.getLogger(Main.class);

    public static void main(String[] args) {
        try {
            System.out.println("Режим сборки: " + loadDeliveryMode());

            if (args.length == 1 && "--demo".equals(args[0])) {
                runMonitoringDemo();
                return;
            }

            if (args.length == 1 && "--serve".equals(args[0])) {
                MonitoringServer.start();
                return;
            }

            if (args.length == 0
                    || (args.length == 1 && "--config-demo".equals(args[0]))) {
                runConfigDemo();
                return;
            }

            throw new IllegalArgumentException(
                    "Допустимые режимы: --config-demo, --demo, --serve"
            );
        } catch (IOException | IllegalArgumentException exception) {
            LOG.error("Ошибка запуска или конфигурации: {}", exception.getMessage());
            System.exit(1);
        }
    }

    private static void runConfigDemo() throws IOException {
        ApplicationConfig config = ApplicationConfig.loadSelected();

        LOG.info(
                "Конфигурация загружена: environment={}, minimum={}, delivery={}",
                config.environment(),
                config.minOrderAmount(),
                config.deliveryCost()
        );

        String expectedEnvironment = System.getenv("APP_ENV");

        if (expectedEnvironment != null
                && !expectedEnvironment.equals(config.environment())) {
            throw new IllegalArgumentException(
                    "APP_ENV не совпадает с app.environment файла"
            );
        }

        String token = System.getenv("ADMIN_PROMO_TOKEN");

        OrderRepository repository = new InMemoryOrderRepository();
        OrderService service = new OrderService(repository, config, token);

        Customer customer = new Customer(
                1,
                "Демо-клиент",
                "+375291234567"
        );

        List<BigDecimal> amounts = List.of(
                new BigDecimal("15.00"),
                new BigDecimal("25.00")
        );

        long id = 1;

        for (BigDecimal amount : amounts) {
            System.out.println();
            System.out.println("Проверка заказа на " + amount + " BYN");

            Order order = new Order(
                    id++,
                    customer,
                    List.of(
                            new Dish(1, "Тестовый обед", amount)
                    )
            );

            try {
                service.placeOrder(order);

                System.out.println("Заказ оформлен.");
                System.out.println("Стоимость блюд: " + amount + " BYN");
                System.out.println(
                        "Стоимость доставки: "
                                + config.deliveryCost()
                                + " BYN"
                );
                System.out.println(
                        "Итого с доставкой: "
                                + service.calculatePayableAmount(order)
                                + " BYN"
                );
                System.out.println(
                        "Итого после административного промокода: "
                                + service.applyAdminPromo(order, token)
                                + " BYN"
                );
            } catch (IllegalStateException exception) {
                System.out.println("Отказ: " + exception.getMessage());
            }
        }

        System.out.println();
        System.out.println(
                "Количество оформленных заказов: "
                        + repository.findAll().size()
        );
    }

    private static void runMonitoringDemo() throws IOException {
        MonitoringServer monitoring = MonitoringServer.start();

        BufferedReader input = new BufferedReader(
                new InputStreamReader(System.in)
        );

        System.out.println("Введите demo, чтобы выполнить три заказа.");

        String command;

        while ((command = input.readLine()) != null) {
            if (!"demo".equalsIgnoreCase(command.trim())) {
                System.out.println("Введите demo.");
                continue;
            }

            demonstrateMonitoredOrder(monitoring, "25.00");
            demonstrateMonitoredOrder(monitoring, "20.00");
            demonstrateMonitoredOrder(monitoring, "12.00");

            System.out.println(
                    "Обновите /metrics. Для повтора снова введите demo."
            );
        }
    }

    private static void demonstrateMonitoredOrder(
            MonitoringServer monitoring,
            String price
    ) {
        try {
            Order order = monitoring.submitDemoOrder(
                    new BigDecimal(price)
            );

            System.out.println(
                    "Заказ "
                            + order.getId()
                            + " на "
                            + price
                            + " BYN принят."
            );
        } catch (IllegalStateException exception) {
            System.out.println(
                    "Ожидаемый отказ: " + exception.getMessage()
            );
        }
    }

    private static String loadDeliveryMode() throws IOException {
        try (InputStream input = Main.class.getResourceAsStream("/application.properties")) {
            if (input == null) {
                return "day";
            }

            Properties properties = new Properties();
            properties.load(input);

            return properties.getProperty("delivery.mode", "day");
        }
    }
}
