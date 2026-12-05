# Лабораторная работа 2 — вариант 16

## Объём проверки

Проверена рабочая копия `labsjava/main` на ветке `lab5` (не `labsjava_lab5tmp`). Код не изменялся. Сопоставлены текущие исходники и полезные исторические точки `8f6d978` (Лаба 2) и `78e9cdb` (Лаба 3). В этой методичке зафиксировано, что можно показать по статическому коду; запуск Maven и стенда в рамках проверки не выполнялся.

Вариант 16: `users`, `translation-projects`, `source-segments`, `translations`, `editorial-comments`.

## Структура проекта и точные пути

- Maven: `main/pom.xml` (Spring Boot 3.4.0, Java 17, Web, Validation, JPA, Security, PostgreSQL).
- Точка входа: `main/src/main/java/org/example/App.java`.
- Контроллеры: `main/src/main/java/org/example/controller/` — по одному для пяти сущностей; `AuthController` содержит Basic-регистрацию/CSRF, `TokenAuthController` — JWT.
- Сервисы: `main/src/main/java/org/example/service/`.
- Репозитории: `main/src/main/java/org/example/repository/`.
- Модели: `main/src/main/java/org/example/model/`.
- DTO и мапперы: `main/src/main/java/org/example/dto/` и `main/src/main/java/org/example/mapper/`.
- Безопасность: `main/src/main/java/org/example/security/`.
- Единый обработчик ошибок: `main/src/main/java/org/example/exception/GlobalExceptionHandler.java`.
- Запросы для демонстрации: `main/http/api.http`; окружение клиента: `main/http/http-client.env.json`.
- README текущего проекта: `main/README.md`.

### Слои

Для каждой предметной сущности видна цепочка Controller → Service → Repository → JPA Model. HTTP-ответы формируются через DTO/Mapper, а ошибки — через исключения и `GlobalExceptionHandler`. Это подтверждено классами `*Controller`, `*Service`, `*Repository`, `*Response` и `*Mapper`; прямого обращения контроллеров к репозиториям не обнаружено.

## Сущности и REST

| Сущность | Базовый путь | Статическая реализация |
|---|---|---|
| users | `/api/users` | список/чтение, создание, PATCH, DELETE; `/me` |
| translation-projects | `/api/translation-projects` | список/чтение, POST, PATCH, DELETE; `/start`, `/complete` |
| source-segments | `/api/source-segments` | список/чтение, POST, PATCH, DELETE; `/project/{projectId}` |
| translations | `/api/translations` | список/чтение, POST, PATCH, DELETE; `/segment/{segmentId}`; `/submit`, `/approve`, `/request-changes` |
| editorial-comments | `/api/editorial-comments` | список/чтение, POST, PATCH, DELETE; `/translation/{translationId}`; `/resolve` |

Коды, заявленные контроллерами: чтение `200`, создание `201`, успешный PATCH `200`, DELETE `204`; ошибки централизованно заявлены как `400`, `401`, `403`, `404`, `409` (часть security-ответов задаётся фильтрами). Сценарные POST возвращают `200` с DTO.

### Важная оговорка о формулировке «пять REST методов»

В рамках задания проверяются пять операций/сценарных REST-методов, а не пять различных HTTP-глаголов. Текущий код содержит требуемые CRUD и сценарные POST-операции; отсутствие `PUT` не является пробелом по согласованному условию.

## Серверное время

Все пять JPA-моделей имеют `createdAt`/`updatedAt`, `@PrePersist` и `@PreUpdate`; время выставляется сервером через `LocalDateTime.now(ZoneOffset.UTC)`. DTO возвращают эти поля. Пользовательский `version` реализует оптимистическую блокировку. JWT отдельно использует `Instant`.

Ограничение статической реализации: это UTC без часового пояса (`LocalDateTime` и PostgreSQL `TIMESTAMP`), а не тип timezone-aware. Нельзя по одному JSON-значению доказать смещение/зону — на демонстрации следует явно сказать «серверное UTC-время без offset».

## Демонстрация

1. Открыть `main/http/http-client.env.json`, проверить `baseUrl` и учётные данные.
2. Выполнить `GET /api/auth/csrf`, сохранить cookie `XSRF-TOKEN` и повторить значение в `X-XSRF-TOKEN` для POST/PATCH/DELETE (кроме Bearer `/auth/**`).
3. Выполнить блоки `3.3–3.13` из `main/http/api.http`: чтение пяти сущностей и связанных выборок.
4. Выполнить CRUD-блок `4.1–4.24`: создание проекта → сегмента → запуск → перевод → отправка → комментарий → закрытие → удаления. Проверять коды `201/200/204`, а негативные проверки — `403/409`.
5. Для пяти stateful-сценариев выполнить `5.1–5.22`: запуск, отправка, request-changes, resolve, approve, complete.
6. Для демонстрации времени сохранить ответ создания и PATCH, сравнить `createdAt` (не меняется) и `updatedAt` (обновляется); это проверка поведения, а не только чтение исходников.

## Вопросы к защите

1. Где проходит граница Controller/Service/Repository?
2. Почему статус проекта/перевода меняется отдельными POST-операциями, а не через PATCH?
3. Как обеспечивается запрет редактирования завершённого проекта?
4. Как проверяется, что перевод принадлежит текущему автору?
5. Что означает `201`, `204`, `403` и `409` в данном API?
6. Почему в запросах нужен CSRF-токен при Basic, но не нужен для Bearer?
7. Где и в какой зоне создаются `createdAt` и `updatedAt`?
8. Что делает `@Version` при конкурентных PATCH?

## Подтверждённые ограничения и пробелы (статические)

- В проекте фактически четыре различных HTTP-глагола (`GET/POST/PATCH/DELETE`); `PUT` не найден. Это пробел только при буквальном требовании пяти разных verb-методов.
- Документация API не является OpenAPI/Swagger: контракт приходится показывать по `api.http` и README.
- Время — `TIMESTAMP`/`LocalDateTime` в UTC, без offset.

## Отдельно о runtime

По финальной сводке владельца рабочей копии, 45 тестов уже пройдены на H2, включая HTTPS и конкурентный refresh (ровно один `200` и один `401`); это подтверждает тестовый runtime для соответствующих сценариев. PostgreSQL/Docker-runtime в рамках этой проверки не запускался, поэтому миграцию схемы, реальные права PostgreSQL и поведение на текущей БД отдельно не подтверждаю. Текущий `http-client.env.json` согласован с seed: имена переменных `annaUser`/`borisUser` сохранены для коллекции, значения — `ngkoka`/`pikachu` и seed-пароли.
