# ЛР6. Мониторинг сервиса доставки еды

Вариант 5. Micrometer регистрирует счётчики в `OrderService`. Prometheus опрашивает `/metrics` каждые 5 секунд. Grafana получает данные из Prometheus и автоматически загружает дашборд с пятью панелями.

## Сборка и запуск

Нужны Java 17+, Maven и Docker Desktop с Linux-контейнерами. Из корня проекта:

```powershell
mvn clean compile checkstyle:check test package
java -jar target/food-delivery-1.0-SNAPSHOT.jar --serve
```

Во втором терминале:

```powershell
docker compose up -d
```

- [Метрики приложения](http://localhost:8081/metrics)
- [Prometheus Targets](http://localhost:9090/targets). У цели `food-delivery` должен появиться статус `UP`.
- [Prometheus Query](http://localhost:9090/query)
- [Дашборд «Мониторинг доставки еды»](http://localhost:3000/d/food-delivery-lr6). При первом входе используйте `admin` / `admin`.
- В Grafana откройте **Explore**, выберите источник `Prometheus` и выполните запрос `application_operations_total`, чтобы проверить подключение.

Команда `docker compose down` останавливает мониторинг. Java останавливается через Ctrl+C. Запуск JAR без `--serve` показывает три консольных сценария из ЛР5.

## Эксперимент

Сначала дождитесь первого сбора метрик. Откройте `/metrics` и выполните запросы в Prometheus:

| PromQL | Что измеряет |
| --- | --- |
| `application_operations_total{job="food-delivery"}` | Все попытки оформления заказа |
| `application_operations_success_total{job="food-delivery"}` | Успешные попытки |
| `application_operations_error_total{job="food-delivery"}` | Попытки, завершившиеся исключением |
| `food_delivery_orders_total{job="food-delivery"}` | Заказы, успешно сохранённые в репозитории. Это индивидуальная метрика варианта 5 |

Затем в локальном терминале выполните три успешных заказа по 25 BYN и один заказ на 12 BYN. Минимальная сумма заказа составляет 20 BYN.

```powershell
1..3 | ForEach-Object { curl.exe -i -X POST http://localhost:8081/demo/orders/success }
curl.exe -i -X POST http://localhost:8081/demo/orders/error
```

Успешный запрос возвращает HTTP 201 и ID заказа. Ошибочный возвращает HTTP 422. Через один цикл опроса повторите запросы PromQL и обновите дашборд. После запуска нового процесса значения меняются с **0 / 0 / 0 / 0** на **4 / 3 / 1 / 3**. При продолжении эксперимента соответствующие приращения составят **+4 / +3 / +1 / +3**. На графике общее число попыток вырастет на четыре.

При отказе лог `Order total is below the minimum` содержит ID и сумму конкретного заказа. Счётчик ошибок показывает, сколько таких и других неудачных попыток произошло с момента запуска. По графику можно увидеть, когда показатель вырос.

## Jenkins

Для отдельного удалённого репозитория ЛР6:

```powershell
git remote add origin <URL-репозитория-ЛР6>
git push -u origin HEAD
```

Создайте **Pipeline** с **Pipeline script from SCM**, выберите Git, URL и ветку ЛР6, установите Script Path `Jenkinsfile`. Pipeline использует Windows-агент и путь к Maven из ЛР5 `D:\Programs\Maven\apache-maven-3.9.16\bin`. Для запуска на другом агенте укажите его путь к Maven.

После запуска сверьте SHA в Checkout с `git rev-parse HEAD`. Стадии Build, Static Analysis, Test и Package должны завершиться успешно. Jenkins публикует результаты JUnit и архивирует исполняемый JAR. Для профиля `night` имя артефакта будет `food-delivery-night-1.0-SNAPSHOT.jar`.

Для демонстрации полного цикла измените в `MonitoringServer` сумму ошибочного демозаказа с 12 на 15 BYN. После коммита и отправки запустите Pipeline. Запустите JAR из его артефактов и повторите эксперимент. В ответе HTTP 422 и логе появится новая сумма, а Prometheus и Grafana покажут прирост счётчика ошибок.
