# Лабораторная работа 3 — вариант 16

## Объём проверки

Методичка описывает текущий модуль `labsjava/main`. Для сравнения с ранними версиями: `8f6d978` — ЛР2 с хранением в памяти, `78e9cdb` — ЛР3 с PostgreSQL. Результаты текущего прогона и его ограничения — в [общей сводке](README.md#результат-проверки).

## Требуемая модель

Пять сущностей варианта 16:

1. `users` — пользователь, роль `TRANSLATOR|EDITOR|ADMIN`, статус `ACTIVE|BLOCKED`.
2. `translation_projects` — владелец, язык, статус `DRAFT|IN_PROGRESS|COMPLETED`.
3. `source_segments` — сегмент проекта, уникальный порядковый номер.
4. `translations` — перевод сегмента автором, статус `DRAFT|SUBMITTED|APPROVED|REJECTED`.
5. `editorial_comments` — замечание к переводу, статус `OPEN|RESOLVED`.

## Точные файлы PostgreSQL и окружения

- `main/docker-compose.yml`: `postgres:16-alpine`, БД `translation`, owner `translation_owner`, порт `5432`, volume `translation_pgdata`, init-скрипты из `main/db/init`.
- `main/db/init/01-schema.sql`: пять таблиц, внешние ключи, статусы CHECK, NOT NULL, уникальности, partial unique index approved-перевода.
- `main/db/init/02-app-user.sh`: отдельная роль `translation_app`, выдача DML и sequence-привилегий, запрет `DELETE` на `user_sessions`, запрет CREATE в public.
- `main/db/init/03-seed.sql`: seed пользователей, два проекта, три сегмента, два перевода, замечание.
- `main/db/migrations/001-version-and-approved-index.sql`, `002-security.sql`, `003-user-sessions.sql`: последующие изменения; init-каталог и migrations не подключены автоматически одним compose-механизмом.
- `main/.env`: `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, owner password, `APP_ADMIN_*`, `JWT_*`.
- `main/.env.example`: шаблон окружения для безопасной настройки без публикации локальных секретов.
- `main/src/main/resources/application.properties`: `${DB_URL}`, `${DB_USERNAME}`, `${DB_PASSWORD}`, `${APP_SEED}`, admin и JWT настройки; `ddl-auto=validate`.
- `main/src/main/java/org/example/config/EnvFile.java`: загрузка `.env` или `main/.env` перед Spring Boot в `App.java`.

### Замечание по секретам

Локальный `.env` игнорируется Git и не отслеживается. Для публикации используйте только [шаблон `.env.example`](../.env.example) без реальных паролей и JWT-секрета.

## Связи и ограничения

`01-schema.sql` подтверждает:

- `translation_projects.owner_id → users.id`;
- `source_segments.project_id → translation_projects.id ON DELETE CASCADE`;
- `translations.segment_id → source_segments.id ON DELETE CASCADE`;
- `translations.author_id → users.id`;
- `editorial_comments.translation_id → translations.id ON DELETE CASCADE`;
- уникальность `(project_id, sequence_number)` и `sequence_number >= 1`;
- CHECK допустимых статусов и NOT NULL основных полей;
- partial unique index `translations_one_approved_per_segment` для не более одного `APPROVED` на сегмент.

На JPA-уровне сущности также используют `@Version`, каскад комментариев, server callbacks времени и связи `@ManyToOne`; сервисы дублируют бизнес-проверки. Удаление пользователя при ссылках и остальные доменные правила должны подтверждаться runtime: часть внешних ключей оставляет default `NO ACTION`, а пользовательское поведение реализовано сервисом.

## Отдельная роль и env: что показать

1. До запуска проверить, что `.env` не публикуется и содержит значения, отличные от примеров.
2. Выполнить `docker compose up -d` из `main` (одним исполнителем).
3. Показать `\du`, `\l`, `\dp` и `information_schema.role_table_grants` для `translation_app`; отдельно показать отсутствие CREATE и отсутствие DELETE для `user_sessions`.
4. Проверить подключение приложения с `DB_USERNAME=translation_app`, а DDL — что роль не может выполнить. Не пытаться обходить права.
5. Показать `spring.jpa.hibernate.ddl-auto=validate`: приложение не должно создавать схему само.

## Seed и точные демонстрационные данные

`03-seed.sql` вставляет `ngkoka` (TRANSLATOR, `Pass123`) и `pikachu` (EDITOR, `pika-pika`), проекты `Вера в бога` (id 1, DRAFT) и `Письма счастья` (id 2, IN_PROGRESS), сегменты id 1–3, переводы id 1–2 и открытое замечание id 1. Важно: эти значения зависят от пустой БД и последовательностей; нельзя считать ID гарантированными после повторного запуска или существующих данных. Пароли в seed не соответствуют текущим строгим требованиям регистрации — для учебного seeded-входа надо проверить реальный механизм авторизации и не использовать это как production-образец. Имена переменных коллекции `annaUser`/`borisUser` сохранены для совместимости сценариев, но текущие значения согласованы с SQL-seed: `ngkoka`/`pikachu` и соответствующие seed-пароли; действующего разрыва между коллекцией и seed нет.

## 5 stateful операций и минимум две сущности

Текущий код статически содержит и коллекция `main/http/api.http` демонстрирует как минимум пять операций, изменяющих состояние:

1. `POST /api/translation-projects/{id}/start`: проект меняет `DRAFT → IN_PROGRESS`, требует сегмент.
2. `POST /api/translations/{id}/submit`: перевод `DRAFT/REJECTED → SUBMITTED`, проверяет проект и комментарии.
3. `POST /api/translations/{id}/request-changes` либо создание editorial comment: перевод становится `REJECTED`, создаётся `editorial_comments` (`translations + comments`).
4. `POST /api/editorial-comments/{id}/resolve`: комментарий `OPEN → RESOLVED`, связанная сущность — перевод/проект через проверки.
5. `POST /api/translations/{id}/approve`: перевод `SUBMITTED → APPROVED` и влияет на условие завершения проекта.
6. `POST /api/translation-projects/{id}/complete`: проект становится `COMPLETED`, проверяет все сегменты и утверждённые переводы.

Таким образом, требования «5 операций» и «минимум 2 операции затрагивают 2 сущности» статически покрыты: request-changes и complete явно изменяют/проверяют несколько связанных сущностей; approve влияет на возможность complete. Для строгого смысла «изменяют две строки в БД атомарно» это нужно подтвердить SQL/runtime: сервисы помечены `@Transactional`, но фактические строки следует проверить запросами.

## Коллекция CRUD + сценарии

`main/http/api.http` — единая коллекция (691 строка):

- блок 1 — CSRF, регистрация, отказные ответы;
- блок 2 — административные пользователи;
- блок 3 — чтение сущностей и relation endpoints;
- блок 4 (`4.1–4.24`) — CRUD пяти сущностей, роли и запреты;
- блок 5 (`5.1–5.22`) — согласование от запуска до завершения и возврат с замечанием;
- блок 6 — запрещённые удаления и каскад;
- блок 7 — JWT access/refresh и повторное предъявление refresh.

README (`main/README.md`) описывает сущности, CRUD, stateful-операции, роли, ошибки, запуск и коллекцию. Это удовлетворяет наличию README, но несоответствие `.env.example` следует исправить в документации/поставке, не в рамках этой проверки.

## Демонстрация по шагам

1. На чистой PostgreSQL-схеме поднять compose и убедиться в seed/ролях.
2. Запустить приложение одним процессом, не параллельно с другим Maven.
3. Выполнить `http/api.http` по блокам 1–7, начиная с CSRF и проверки авторизации.
4. Наблюдать HTTP-коды: успешные `201/200/204`, нарушения прав `403`, доменные конфликты `409`, аутентификация `401`.
5. После stateful-сценариев выполнить SQL-проверки статусов и связей: все сегменты проекта, approved-переводы, открытые/закрытые comments.
6. Проверить server timestamps и `version` после PATCH/конкурентной операции.

## Вопросы к защите

1. Почему отдельная роль приложения не должна иметь DDL?
2. Какие связи каскадируют удаление, а какие намеренно блокируют пользователя?
3. Как partial unique index предотвращает два approved-перевода?
4. Почему `ddl-auto=validate` важен при SQL-схеме?
5. Где задаются env-переменные и что происходит при наличии системного env?
6. Какие две операции изменяют более одной сущности и какова транзакционная граница?
7. Почему повторная отправка с открытым замечанием даёт `409`?
8. Почему seed-ID нельзя считать стабильными?
9. Как проверить, что пароль не возвращается DTO?
10. Какие проверки выполняет БД, а какие только сервис?

## Подтверждённые ограничения: статические

- Init-скрипты не являются миграционным механизмом: существующая БД требует ручного применения `db/migrations/*.sql`; compose подключает только `db/init`.
- В локальном `.env` лежат секреты/пароли в открытом виде; это риск хранения секретов для репозитория (не exploit). Шаблон `.env.example` присутствует.
- Seed использует фиксированные ID и слабые/нестандартные для текущей валидации пароли; повторяемость и вход зависят от чистоты БД.
- Время хранится в `TIMESTAMP`/`LocalDateTime` без timezone offset.

## Отдельно о runtime

Подтверждено финальной сводкой владельца рабочей копии: 45 тестов уже пройдены на H2, включая HTTPS и конкурентный refresh (ровно один `200` и один `401`). Это покрывает тестовый runtime соответствующих API/security-сценариев. PostgreSQL/Docker-runtime в рамках этой проверки не запускался, поэтому применение init/migrations, права `translation_app`, seed на конкретной БД и PostgreSQL-каскады отдельно не подтверждены. Текущий `http-client.env.json` согласован с `03-seed.sql`: переменные `annaUser`/`borisUser` содержат `ngkoka`/`pikachu`.
