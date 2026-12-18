package by.university.fooddelivery.config;

import java.io.IOException;
import java.io.Reader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

public record ApplicationConfig(
        String environment,
        BigDecimal minOrderAmount,
        BigDecimal deliveryCost
) {
    public ApplicationConfig {
        if (!"dev".equals(environment) && !"test".equals(environment)) {
            throw new IllegalArgumentException(
                    "app.environment: допустимы только dev и test"
            );
        }

        if (minOrderAmount == null || minOrderAmount.signum() <= 0) {
            throw new IllegalArgumentException(
                    "order.min.amount: значение должно быть больше нуля"
            );
        }

        if (deliveryCost == null || deliveryCost.signum() < 0) {
            throw new IllegalArgumentException(
                    "delivery.cost: значение не может быть отрицательным"
            );
        }
    }

    public static ApplicationConfig loadSelected() throws IOException {
        String file = System.getProperty("app.config");

        if (file == null || file.isBlank()) {
            throw new IllegalArgumentException(
                    "Не задан путь к конфигурации: используйте -Dapp.config=..."
            );
        }

        return load(Path.of(file));
    }

    public static ApplicationConfig load(Path file) throws IOException {
        if (!Files.isRegularFile(file)) {
            throw new IOException("Файл конфигурации не найден: " + file);
        }

        Properties properties = new Properties();

        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            properties.load(reader);
        }

        return new ApplicationConfig(
                required(properties, "app.environment"),
                decimal(properties, "order.min.amount"),
                decimal(properties, "delivery.cost")
        );
    }

    private static String required(Properties properties, String key) {
        String value = properties.getProperty(key);

        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(
                    "Отсутствует обязательный параметр: " + key
            );
        }

        return value.trim();
    }

    private static BigDecimal decimal(Properties properties, String key) {
        String value = required(properties, key);

        try {
            return new BigDecimal(value);
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException(
                    key + ": требуется число"
            );
        }
    }
}
