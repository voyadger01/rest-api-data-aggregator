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

- JDK 25 или новее;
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

