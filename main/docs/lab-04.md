# Лабораторная работа 4 — безопасность и демонстрация API

## Объём и актуальные пути

Документ составлен по текущему коду `labsjava/main`; код не изменялся.

- Конфигурация: `src/main/java/org/example/security/SecurityConfig.java`.
- Basic-пользователь: `security/AppUserDetailsService.java`, `security/AppUserDetails.java`.
- CSRF: `controller/AuthController.java` и `SecurityConfig.java`.
- Политики доступа: `security/AccessPolicy.java`, `@PreAuthorize` в контроллерах.
- Хеширование и правила пользователей: `service/UserService.java`.
- Единый REST-ответ ошибок: `security/RestAuthenticationEntryPoint.java`, `security/RestAccessDeniedHandler.java`, `exception/GlobalExceptionHandler.java`.
- Коллекция: `http/api.http`; окружения `dev` и `https`: `http/http-client.env.json`.
- Тесты: `src/test/java/org/example/` — `SecurityTest`, `CsrfFlowTest`, `RulesTest`, `ControllerTest`, `JwtSessionTest`, `HttpsSmokeTest`, `AppTest`.

## Basic-аутентификация

`DaoAuthenticationProvider` загружает пользователя из PostgreSQL/H2 через `AppUserDetailsService`, проверяет пароль через `BCryptPasswordEncoder`, а `AppUserDetails` превращает роль в authority `ROLE_TRANSLATOR`, `ROLE_EDITOR` или `ROLE_ADMIN`. Для заблокированного пользователя `isAccountNonLocked()` возвращает `false`, поэтому наружу выдаётся обычный `401` без раскрытия причины.

Spring Security настроен stateless: сессии, form login и logout отключены. Запрос отправляется с `Authorization: Basic base64(username:password)`. При `401` ответ JSON имеет `{status,message}` и заголовок `WWW-Authenticate: Basic realm="translation-api"`.

Проверка:

```http
GET {{baseUrl}}/api/users/me
Authorization: Basic {{annaUser}}:{{annaPassword}}
```

Ожидается `200`. Без заголовка или с неверным паролем — `401`; заблокированный пользователь также не должен отличаться по сообщению.

## BCrypt и регистрация

`UserService.createUser` никогда не сохраняет raw password: вызывается `passwordEncoder.encode(rawPassword)`. Регистрация через `POST /api/auth/register` принудительно назначает роль `TRANSLATOR`; поля роли/статуса от клиента не должны повышать привилегии. Проверяются уникальные username/email, требования DTO к паролю и запрет содержать username. Ответ `UserResponse` не содержит hash.

Демонстрация:

1. `GET /api/auth/csrf`.
2. `POST /api/auth/register` с `X-XSRF-TOKEN` — `201`.
3. Повторить username/email — `409`.
4. Попробовать слабый пароль — `400`.
5. Проверить `GET /api/users/me` новым пользователем.

## CSRF

`CookieCsrfTokenRepository.withHttpOnlyFalse()` выставляет cookie `XSRF-TOKEN`; `GET /api/auth/csrf` возвращает имя заголовка, параметра и токен. Для изменяющих Basic-запросов (`POST`, `PATCH`, `DELETE`) значение cookie повторяется в `X-XSRF-TOKEN`. При отсутствии/ошибке токена `RestAccessDeniedHandler` возвращает `403` с сообщением о CSRF.

CSRF игнорируется для `/auth/**` и запросов с Bearer, поскольку JWT-запросы не используют cookie-аутентификацию. Это не отменяет проверку прав.

## Роли и права

| Возможность | TRANSLATOR | EDITOR | ADMIN |
|---|---:|---:|---:|
| Читать предметные сущности | да | да | да |
| Список/создание/удаление пользователей | нет | нет | да |
| Создавать проект | на себя | на себя | любого владельца |
| Создавать перевод | свой автор | нет | любого автора |
| Оставлять/редактировать/удалять editorial comment | нет | да | да |
| Утверждать и возвращать перевод | нет | да | да |
| Закрывать замечание | автор перевода | да | да |

Методовые ограничения находятся в `@PreAuthorize` контроллеров и `SecurityConfig`; связи с владельцем/автором дополнительно проверяет `AccessPolicy`. Нельзя менять чужой проект/перевод, повышать себе роль, менять собственные роль/status администратора или удалять себя.

## Сценарий коллекции

В `http/api.http` выполнять последовательно:

1. **1.1–1.11** — CSRF, регистрация, отсутствие auth, неверный пароль, профиль и запреты обычного пользователя.
2. **2.1–2.7** — admin создаёт редактора, блокирует/разблокирует пользователя и получает ожидаемые `403/409`.
3. **3.1–3.13** — чтение пяти сущностей и relation endpoints.
4. **4.1–4.24** — CRUD и отказные проверки для ролей.
5. **5.1–5.22** — запуск проекта, submit, request changes, resolve, approve, complete.
6. **6.1–6.6** — ограничения удаления и каскад проекта.
7. **7.1–7.9** — дополнительная JWT-сессия (если входит в проверяемую версию).

В текущем окружении имена переменных `annaUser`/`borisUser` сохранены, но значения совпадают с seed: `ngkoka`/`pikachu`; доступны `dev` (`http://localhost:8080`) и `https` (`https://localhost:8443`).

## Тесты и HTTPS

По финальной сводке текущей рабочей копии пройдены **45 тестов на H2**, включая HTTPS smoke-сценарий и конкурентный refresh (ровно один `200` и один `401`). Для защиты показать классы `SecurityTest`, `CsrfFlowTest`, `RulesTest`, `JwtSessionTest`, `HttpsSmokeTest` и объяснить, что H2 подтверждает прикладные сценарии, но не заменяет проверку PostgreSQL-роли, init SQL, миграций и ограничений на реальной БД.

## Вопросы к защите

1. Почему Basic и CSRF совместно требуют cookie и заголовок?
2. Почему JWT/Bearer может игнорировать CSRF?
3. Где именно получается `ROLE_` authority?
4. Как доказать, что пароль хранится BCrypt-хешем?
5. Почему регистрация не может назначить `ADMIN`?
6. Чем отличаются `401` и `403` в обработчиках?
7. Как `AccessPolicy` защищает связи владелец/автор?
8. Что проверяют H2-тесты и что остаётся PostgreSQL runtime-проверкой?
9. Как повторить тот же сценарий по HTTPS и что нужно учитывать для сертификата?

## Ограничения проверки

Результаты Maven и проверка живого HTTPS-коннектора приведены в [общей сводке](README.md#результат-проверки). Живой PostgreSQL не запускался: Docker Engine был недоступен. Секреты из локального окружения не публикуются.
