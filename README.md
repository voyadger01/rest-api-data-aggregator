# REST API Data Aggregator

Многопоточное Java-приложение на Spring Boot, которое периодически опрашивает три открытых REST API, приводит ответы к общей модели `ApiRecord` и сохраняет результаты в JSON или CSV.

## Используемые API

| Источник | API | Данные | Query-параметры |
|---|---|---|---|
| `weather` | [Open-Meteo](https://open-meteo.com/en/docs) | Текущая погода по координатам | `latitude`, `longitude`, `current`, `timezone` |
| `users` | [JSONPlaceholder](https://jsonplaceholder.typicode.com/) | Профили пользователей с адресами и компаниями | `username` |
| `comments` | [DummyJSON Comments](https://dummyjson.com/docs/comments) | Комментарии, реакции и данные авторов | `sortBy`, `order` |

В `application.yml` для каждого источника настроено по два набора параметров. Каждый набор является отдельной периодической задачей.

## Требования

- JDK 21 или новее;
- Gradle Wrapper (входит в репозиторий).

## Конфигурация

Настройки находятся в `src/main/resources/application.yml`:

- `aggregator.polling.n` — максимальное число одновременно выполняемых задач;
- `aggregator.polling.t` — минимальная задержка в секундах между завершением задачи и её следующим запуском;
- `aggregator.polling.format` — ключ формата зарегистрированного хранилища (например, `json` или `csv`);
- `aggregator.polling.file` — путь к файлу результатов (по умолчанию `data/results.json`);
- `aggregator.polling.append` — добавлять ли новые записи к существующим;
- `aggregator.polling.sources` — наборы параметров запросов для каждого API.

В теле `POST /polling/start` все поля необязательны. Неуказанные настройки берутся из YAML. Переданные наборы параметров полностью заменяют YAML-наборы только для соответствующих источников; остальные источники сохраняют настройки из конфигурации.

## Сборка, запуск и тестирование

```bash
./gradlew clean test
./gradlew jacocoTestReport
./gradlew check
./gradlew bootRun
```

В Windows используйте `gradlew.bat`.

`check` запускает проверку JaCoCo и завершится ошибкой, если покрытие строками ниже 70%. HTML-отчёт находится в `build/reports/jacoco/test/html/index.html`, XML-отчёт — в `build/reports/jacoco/test/jacocoTestReport.xml`.

Тесты используют Mockito и MockMvc. Вызовы внешних API в тестах не выполняются. Многопоточные сценарии проверяются с помощью `CountDownLatch` и ограниченного ожидания, без опоры на одиночный `Thread.sleep()`.

## REST API

### Запустить опрос

```bash
curl -X POST http://localhost:8080/polling/start \
  -H 'Content-Type: application/json' \
  -d '{}'
```

Можно переопределить настройки и наборы параметров для одного или нескольких источников:

```bash
curl -X POST http://localhost:8080/polling/start \
  -H 'Content-Type: application/json' \
  -d '{
    "n": 4,
    "t": 20,
    "format": "csv",
    "file": "data/results.csv",
    "append": true,
    "sources": {
      "weather": [
        {"latitude":"48.8566", "longitude":"2.3522", "current":"temperature_2m,relative_humidity_2m", "timezone":"auto"},
        {"latitude":"35.6762", "longitude":"139.6503", "current":"temperature_2m,relative_humidity_2m", "timezone":"auto"}
      ]
    }
  }'
```

### Остановить опрос

```bash
curl -X POST http://localhost:8080/polling/stop
```

Остановка отменяет будущие запуски, дожидается завершения уже выполняющихся задач и только затем разрешает новый запуск.

### Получить статус

```bash
curl http://localhost:8080/polling/status
```

Возвращаются состояние опроса, значения `n` и `t`, активные источники и число запланированных задач.

### Прочитать данные

```bash
curl http://localhost:8080/data
curl 'http://localhost:8080/data?source=weather'
```

### Коды ошибок

- `400 Bad Request` — некорректное тело запроса или параметры запуска;
- `409 Conflict` — повторный запуск уже работающего опроса или остановка неработающего;
- `500 Internal Server Error` — ошибка чтения файла через `GET /data`; ошибки фоновой записи фиксируются в `[END]`-логе соответствующей задачи.

## Архитектура

```mermaid
flowchart TD
    Client[REST-клиент] --> Controller[PollingController]
    Controller --> Scheduler[PollingScheduler]
    Scheduler --> PlanFactory[PollingPlanFactory]
    PlanFactory --> Plan[Неизменяемый PollingPlan]
    Scheduler --> Pool[ScheduledThreadPoolExecutor]
    Pool --> Runner[PollingTaskRunner]
    Runner --> Aggregator[DataAggregator]
    Aggregator --> Registry[Реестр ApiSource]
    Registry --> Weather[OpenMeteoSource]
    Registry --> Users[JsonPlaceholderUsersSource]
    Registry --> Comments[DummyJsonCommentsSource]
    Aggregator --> Http[HttpTransport]
    Http --> JdkHttp[JDK HttpClient]
    JdkHttp --> External[Внешние REST API]
    Runner --> Storage[DataStorage]
    Storage --> Json[JsonStorage]
    Storage --> Csv[CsvStorage]
```

### Основные компоненты

- `ApiSource` — общий контракт источника: имя, URL, параметры по умолчанию и извлечение данных из ответа. Конкретные источники являются Spring-компонентами и автоматически попадают в реестр. Для подключения нового API достаточно добавить реализацию `ApiSource`; код агрегатора и существующих источников менять не требуется.
- `HttpTransport` — абстракция HTTP-транспорта. `HttpClientService` — реализация на базе стандартного JDK `HttpClient`. `DataAggregator` зависит от интерфейса, поэтому транспорт можно заменить или изолированно подменить в тестах.
- `DataAggregator` — объединяет параметры, вызывает источник, разбирает JSON и создаёт `ApiRecord`.
- `ApiRecord` — единая оболочка данных: источник, время получения, параметры запроса и исходный JSON-payload. Параметры и JSON-дерево защищены от внешней модификации.
- `DataStorage` — контракт хранилища с собственным ключом формата. Реализации автоматически обнаруживаются Spring и регистрируются по этому ключу; для добавления формата достаточно создать новый Spring-компонент, реализующий `DataStorage` и возвращающий уникальный ключ из `format()`. `WriteMode` задаёт режим записи.
- `PollingPlanFactory` — объединяет значения по умолчанию с REST-переопределениями, проверяет параметры и строит неизменяемый план опроса.
- `PollingScheduler` — отвечает только за запуск, остановку, статус, пул потоков и жизненный цикл задач.
- `PollingTaskRunner` — выполняет одну задачу: логирует начало и конец, вызывает агрегатор и передаёт записи хранилищу.
- `AggregatorConfiguration` — единая точка сборки Spring-зависимостей и реестров.
- `PollingController` — тонкий REST-адаптер, который делегирует действия планировщику.

### Потокобезопасность хранилищ

Обе реализации используют общий реестр блокировок `StorageFileLocks`, ключом которого является нормализованный абсолютный путь к файлу. Чтение выполняется под read-lock, а вся операция записи (включая чтение старых данных при `APPEND`) — под write-lock. Поэтому параллельные записи от разных экземпляров хранилища не теряют данные, а чтение не видит частично записанный файл.

Новая версия файла сначала формируется во временном файле в том же каталоге, после чего заменяет целевой через атомарное перемещение (с безопасным fallback, если файловая система не поддерживает atomic move). Это защищает читателей от промежуточного состояния файла.

CSV имеет фиксированную схему из четырёх столбцов: `source`, `timestamp`, `parameters`, `payload`. Сложные параметры и вложенный JSON сохраняются как JSON-строки внутри CSV-ячеек. Для чтения и записи CSV используется Apache Commons CSV.

### Многопоточность и жизненный цикл

Для каждой пары «источник + набор параметров» создаётся отдельная задача `scheduleWithFixedDelay`. Следующий запуск конкретной задачи начинается не ранее чем через `t` секунд после завершения предыдущего запуска этой же задачи. Размер пула равен `n`.

Состояние планировщика защищено одним монитором `lifecycle`; `volatile` для `running` не требуется, потому что все чтения и записи этого поля выполняются внутри синхронизированных секций. Сетевые запросы и файловые операции не выполняются под этим монитором. При остановке новые запуски блокируются, запланированные вызовы отменяются, а уже выполняющиеся задачи завершаются до возврата из `stop()`.

Пул потоков объявлен Spring-бином и закрывается вместе с контекстом приложения. Управление приложением осуществляется через REST API.

Каждый опрос записывает две строки в лог: `[START]` непосредственно перед обращением к источнику и `[END]` после завершения с результатом `OK` или `ERROR`. Время указывается с точностью до миллисекунд, также указываются API и параметры запроса. Логи сохраняются в `logs/application.log` и выводятся в консоль.
