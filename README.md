# 🌪️ Tournado — платформа для аматорських кіберспортивних турнірів

## Про проєкт

Студентські та аматорські турніри досі ведуть у Google Sheets і Discord: сітку креслять вручну, команди не з'являються на гру, карти банять у чаті, а коли капітани подають різний рахунок, організатор годинами розбирає скріншоти. Challonge дає лише статичну сітку, а Faceit дорогий і працює тільки з однією грою.

**Tournado** веде весь цикл турніру в одному вебзастосунку: реєстрація команд → автоматичний Check-in → побудова сітки → кімната матчу з Ready Check, вето карт і реквізитами для входу в гру → взаємне підтвердження рахунку капітанами → у разі спору ШІ читає скріншот і перевіряє нікнейми, а організатор ухвалює рішення в 1 клік → призери і CSV-звіт. **Основний користувач** — організатор студентського чи ком'юніті-турніру з нульовим бюджетом і без помічників. Поруч із ним працюють капітани команд, яким важливо почати гру вчасно. Підтримуються три дисципліни: **Counter-Strike 2** (5v5), **Brawl Stars** (3v3) і **Chess.com** (1v1).

---

## Реалізований функціонал (фінальний MVP)

Реалізовано та працює всі 36 user stories MVP (US-01..US-36). Формулювання й критерії приймання наведено в [`docs/requirements.md`](docs/requirements.md).

| Що вміє застосунок | Історії |
| :--- | :--- |
| Вхід через Steam (OpenID) або magic link на email, профіль з ігровими ID (Steam ID, Supercell tag, нікнейм Chess.com) | US-01, US-02 |
| Команди під дисципліну, інвайт-посилання, індикатор заповненості ростеру | US-03..US-06 |
| Майстер створення турніру: дисципліна, пул карт, ліміт слотів (8/16/32), розклад, публічне посилання | US-07..US-11 |
| Заявки команд, модерація організатором, фіксація складів (Roster Lock) вручну або автоматично в дедлайн | US-12..US-14 |
| Автоматичне відкриття Check-in, підтвердження капітаном, відсіювання неявок | US-15..US-17 |
| Сітка Single Elimination: жеребкування, технічні проходи (Bye), публічний перегляд з оновленням наживо | US-18..US-21 |
| Match Room наживо (WebSocket): Ready Check на 10 хв, технічна поразка, вето карт по 30 с на хід, connect-рядок / код кімнати / посилання на партію | US-22..US-26 |
| Внесення рахунку обома капітанами, автоматичне просування переможця, імпорт результату партії з Chess.com | US-27..US-29 |
| Спір зі скріншотом, лічильник спорів, ШІ розпізнає рахунок і звіряє нікнейми, організатор вирішує в 1 клік | US-30..US-34 |
| Автоматичне завершення турніру, призери, експорт результатів у CSV | US-35, US-36 |

**Що свідомо відклали:** швейцарську систему, генерацію регламенту через ШІ, лист очікування, сповіщення в Discord/Telegram, серії Best of 3, PDF та інфографіку, рейтинги гравців. Що змінили порівняно з початковим планом і чому, описано в [`docs/final-presentation.md`](docs/final-presentation.md) §1.2.

**Стек:** React 19 + TypeScript + Vite + Tailwind · Java 21 + Spring Boot 3 (модульний моноліт) · PostgreSQL 16 + Flyway · Python 3.12 + FastAPI (ШІ-арбітраж, vision-модель Groq) · STOMP/WebSocket · Docker Compose.

---

## Карта репозиторію

```
Tournado/
├── frontend/        клієнт: React 19 + TypeScript + Vite (src/features — екрани, src/api — клієнти API)
├── core/            сервер: Spring Boot 3, модулі identity, teams, tournaments, bracket, matches, integrations, disputes
│   └── src/main/resources/db/   міграції Flyway і демо-дані (db/presentation)
├── ai-service/      ШІ-сервіс на FastAPI: розпізнавання рахунку й нікнеймів на скріншотах спорів
│   └── resources/demo/real/     скріншоти для перевірки спорів
├── docs/            вимоги, архітектура, контракти, тестування
├── prompts/         промпти, якими користувалися на практиках курсу (2.1–6.3)
├── scripts/         test-all.mjs — запуск усіх автотестів однією командою
├── docker-compose.yml  запуск усього стека однією командою
└── .env.example     шаблон змінних оточення
```

| Що шукаєте | Де лежить |
| :--- | :--- |
| Код клієнта | [`frontend/`](frontend/) |
| Код сервера (ядро) | [`core/`](core/) |
| Код ШІ-сервісу | [`ai-service/`](ai-service/) |
| Вимоги: user stories US-01..US-36 і критерії приймання (Gherkin) | [`docs/requirements.md`](docs/requirements.md) |
| Аналіз вимог: сутності, бізнес-правила, NFR | [`docs/analysis/requirements-digest.md`](docs/analysis/requirements-digest.md) |
| Архітектурні рішення (ADR-0001..0009) | [`docs/adr/`](docs/adr/) |
| Контракти: схема БД, REST/WebSocket API, формат помилок | [`docs/contracts/`](docs/contracts/) |
| Тестова стратегія і звіт про якість | [`docs/testing-strategy.md`](docs/testing-strategy.md), [`docs/testing-report.md`](docs/testing-report.md) |
| Звіт ШІ код-рев'ю | [`docs/reviews/PR_5_AI_CODE_REVIEW.md`](docs/reviews/PR_5_AI_CODE_REVIEW.md) |
| Підсумковий звіт: стан MVP, демо, досвід роботи з ШІ | [`docs/final-presentation.md`](docs/final-presentation.md) |
| Матеріали перших тижнів: команда, проблема, персони, ціннісна пропозиція, критичний аналіз | [`docs/discovery/product-discovery.md`](docs/discovery/product-discovery.md) |
| Промпти з практик курсу | [`prompts/`](prompts/) |
| Інструкції для ШІ-асистентів | [`CLAUDE.md`](CLAUDE.md), [`AGENTS.md`](AGENTS.md) |

---

## Локальний запуск з нуля

### Що потрібно встановити

| Програма | Версія | Для чого |
| :--- | :--- | :--- |
| **Docker Desktop** (або Docker Engine + Compose v2) | Docker 24+, Compose 2.20+ | Запуск застосунку. **Цього достатньо**: Java, Node і Python збираються всередині контейнерів |
| Git | будь-яка | Клонування репозиторію |
| JDK | 21+ | Лише для автотестів без Docker-збірки |
| Node.js | 20+ (у контейнері 22) | Лише для автотестів / dev-режиму фронтенду |
| Python | 3.12+ | Лише для автотестів ШІ-сервісу |

Вільні порти на хості: `3000`, `8080`, `8000`, `8025`, `1025`, `5433`. Якщо якийсь зайнятий, змініть його в `.env`.

### Кроки

```bash
git clone https://github.com/DenisKoriavets/Tournado.git
cd Tournado
cp .env.example .env          # Windows PowerShell: Copy-Item .env.example .env
docker compose up --build
```

Перша збірка триває 5–10 хвилин, бо завантажуються Maven- і npm-залежності. Застосунок готовий, коли в логах з'явиться `Started CoreApplication`. Після цього відкрийте:

| Сервіс | Адреса |
| :--- | :--- |
| **Вебзастосунок** | **http://localhost:3000** |
| Пошта для входу (Mailpit) | http://localhost:8025 |
| Core API, health | http://localhost:8080/api/health → `{"status":"UP",...}` |
| ШІ-сервіс, health | http://localhost:8000/api/v1/ai/health |
| PostgreSQL | `localhost:5433`, БД `tournado`, користувач `tournado_user` / `tournado_pass` |

Зупинка: `docker compose down`. Щоб видалити ще й базу та повернутися до чистих демо-даних, виконайте `docker compose down -v`.

### Змінні оточення

Усі змінні та порти описано в [`.env.example`](.env.example). Особистих паролів і платних ключів там немає. Якщо файл `.env` не створити, `docker-compose.yml` підставить ті самі значення за замовчуванням.

| Змінна | Призначення |
| :--- | :--- |
| `POSTGRES_*`, `*_PORT` | База даних і порти сервісів на хості |
| `JWT_SECRET` | Ключ підпису сесійних cookie (локальне значення для розробки) |
| `AI_PROVIDER`, `GROQ_API_KEY`, `GROQ_MODEL` | ШІ-арбітраж. **Ключ необов'язковий**: без нього застосунок працює повністю, лише в картці спору буде «Рахунок не розпізнано» і організатор введе рахунок вручну. Безкоштовний ключ можна взяти на https://console.groq.com/keys |
| `AI_SERVICE_API_TOKEN` | Спільний токен між core і ШІ-сервісом |
| `FLYWAY_LOCATIONS` | Які міграції застосовувати. За замовчуванням разом зі схемою завантажуються демо-дані (`db/presentation`) |

---

## Як перевірити роботу програми

### Тестові дані

Під час першого запуску база автоматично заповнюється демо-даними: 6 турнірів у трьох дисциплінах і 13 команд із гравцями. Дані додає Flyway-скрипт [`core/src/main/resources/db/presentation/R__presentation_demo.sql`](core/src/main/resources/db/presentation/R__presentation_demo.sql). Час у даних рахується від першого запуску стека.

| Турнір | Стан |
| :--- | :--- |
| Студентська ліга CS2 — плей-оф | Іде: півфінал *Kyiv Wolves — Dnipro Rockets* чекає на гру, *Lviv Lions* уже у фіналі |
| Brawl Stars: зимова ліга трійок — фінал | Іде: фінал *Gem Hunters — Brawl Rookies* чекає на гру |
| Зимовий кубок кампусу — CS2 | Check-in: 6 із 7 команд підтвердились |
| Осінній кубок кампусу — CS2 | Завершено: призери та CSV |
| Brawl Stars: новорічний турнір трійок; Шаховий рапід 10+0 на Chess.com | Відкрита реєстрація |

### Тестові доступи

Паролів у системі немає. Вхід відбувається за magic link: натисніть **«Увійти»** у шапці, введіть email, натисніть **«Увійти через пошту (Magic Link)»** і відкрийте посилання з листа в Mailpit (http://localhost:8025) у тому самому вікні браузера. Справжня пошта не потрібна, усі листи потрапляють у Mailpit.

| Роль | Email |
| :--- | :--- |
| Організатор усіх демо-турнірів | `maksym.koval@demo.tournado.ua` |
| Капітан Kyiv Wolves | `wolfie@demo.tournado.ua` |
| Капітан Dnipro Rockets | `rocketman@demo.tournado.ua` |
| Капітани Brawl Stars (Gem Hunters / Brawl Rookies) | `gemhunters@demo.tournado.ua` / `rookies@demo.tournado.ua` |

Будь-яка інша адреса створить нового користувача з порожнім профілем.

### Сценарій перевірки: матч, спір і рішення організатора (≈10 хвилин)

Капітани грають одночасно, тому знадобляться **два окремі вікна браузера**: звичайне та анонімне (Incognito), або два різні браузери.

1. **Каталог і завершений турнір (без входу).** Відкрийте http://localhost:3000: у каталозі є турніри з CS2, Brawl Stars і Chess.com. Відкрийте «Осінній кубок кампусу — CS2», вкладка **«Сітка та призери»**: заповнена сітка з рахунками і п'єдестал. Увійдіть як організатор `maksym.koval@demo.tournado.ua` і натисніть **«Експорт у CSV»**, щоб завантажити звіт.
2. **Кімната матчу.** У вікні A увійдіть як `wolfie@demo.tournado.ua`, у вікні B — як `rocketman@demo.tournado.ua`. В обох вікнах відкрийте «Студентська ліга CS2 — плей-оф» → **«Сітка»** → клікніть на свій півфінал (Kyiv Wolves — Dnipro Rockets). Натисніть **«Я готовий»** в обох вікнах: почнеться вето карт. Капітани по черзі банять карти, на кожен хід дається 30 с, і обидва вікна оновлюються наживо. Після вето з'являться обрана карта та connect-рядок до сервера.
3. **Розбіжність рахунків і спір.** У вікні Wolves введіть рахунок `13 : 2`, у вікні Rockets — `2 : 13`. Рахунки не збігаються, тому матч не закривається. У вікні Wolves відкрийте спір і завантажте скріншот [`ai-service/resources/demo/real/cs2_mirage_13-2_kyiv_wolves_vs_dnipro_rockets.jpg`](ai-service/resources/demo/real/cs2_mirage_13-2_kyiv_wolves_vs_dnipro_rockets.jpg).
4. **Рішення організатора.** В одному з вікон вийдіть і увійдіть як `maksym.koval@demo.tournado.ua`. У турнірі матч у сітці виділено червоним, а на вкладці **«Спори»** з'явився лічильник. Відкрийте картку спору: там скріншот, підказка ШІ (13:2 на користь Kyiv Wolves, звірка нікнеймів із ростерами) і кнопка затвердження в 1 клік. Якщо `GROQ_API_KEY` не задано, у картці буде «Рахунок не розпізнано». Тоді введіть рахунок `13 : 2` вручну.
5. **Результат.** Сітка оновиться без перезавантаження сторінки: Kyiv Wolves перейдуть у фінал проти Lviv Lions.

**Додатково:** той самий шлях можна пройти в Brawl Stars. Для цього відкрийте фінал «Brawl Stars: зимова ліга трійок — фінал» під капітанами `gemhunters@…` / `rookies@…` зі скріншотом [`brawl_stars_victory_gem_hunters_vs_brawl_rookies.png`](ai-service/resources/demo/real/brawl_stars_victory_gem_hunters_vs_brawl_rookies.png). Перевірити створення турніру, команд та інвайтів можна будь-яким новим email: кнопки **«Створити турнір»** і **«Мої команди»**.

---

## Автотести

```bash
npm test          # з кореня: core (JUnit + Testcontainers), frontend (Vitest), ai-service (pytest)
```

Потрібні JDK 21+, Node 20+, Python 3.12+ і запущений Docker (інтеграційні тести core працюють зі справжнім PostgreSQL). Перед першим запуском виконайте `cd frontend && npm ci` та `cd ai-service && python -m venv .venv && .venv/Scripts/pip install -e ".[dev]"` (на Linux/macOS — `.venv/bin/pip`). Глобальний Maven не потрібен, бо в `core/` є Maven Wrapper. Окремі набори запускаються командами `npm run test:core`, `npm run test:frontend` і `npm run test:ai`. Деталі описано в [`docs/testing-strategy.md`](docs/testing-strategy.md).

---

## Команда

Гриценко Артем (Core Platform & Auth) · Коваленко Євгеній (Tournament Engine) · Корявець Денис (Game Integrations & Match Flow) · Соснюк Іван (AI & Automation) · Цьопич Андрій (Frontend).
Проєкт створено в межах курсу «Генеративний ШІ в розробці програмного забезпечення».
