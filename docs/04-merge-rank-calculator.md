# ADR 004 — Злиття `rank-calculator-service` із `match-analytics-service`

**Статус:** Proposed  
**Дата:** 2026-12-08  
**Автор:** Малашенко Назарій (malashenko.nazarii1123@vu.cdu.edu.ua)  
**Область:** `match-analytics-service`, `rank-calculator-service`, Cloud Run deployment  

---

## Контекст (Context)

У поточній реалізації Valorant Tactical Hub розгорнуто як три окремі Micronaut-мікросервіси в Google Cloud Run (`min-instances=0`, `--cpu-boost`, JVM-обмеження `-Xms64m -Xmx256m`):

1. `roster-service` (порт `8080`, БД Neon `roster_db`) — керування складами команд.
2. `match-analytics-service` (порт `8081`, БД Neon `analytics_db`) — прийом результатів матчів та історія ігор.
3. `rank-calculator-service` (порт `8082`, **без БД**) — stateless-сервіс, що містить єдиний контролер `RankController` (`POST /internal/v1/calculate-rating`) та функціональний інтерфейс `RatingPolicy` з детермінованою формулою `defaultCompetitivePolicy` (розрахунок `deltaRR` і `tierStatus`).

Під час виконання сценарію `POST /api/v1/matches/submit` у `MatchApplicationService.submitMatch()` сервіс `match-analytics-service` здійснює серію синхронних HTTP-запитів:
1. `rosterClient.getRoster(...)` → `roster-service` (перевірка статусу `LOCKED`).
2. `rankClient.calculateRating(...)` → `rank-calculator-service` (розрахунок `deltaRR` та `tierStatus`, обгорнутий у `@Retryable(attempts = "3", delay = "1s", multiplier = "2.0")`).
3. `rosterClient.archiveRoster(...)` → `roster-service` (архівація складу, з компенсацією `compensateUnarchive` у разі збою БД).

На практиці в хмарному середовищі виокремлення `rank-calculator-service` створює вузьке місце:
- **Каскадний Cold Start:** якщо `rank-calculator-service` перебуває у стані scale-to-zero (`min-instances=0`), запит `submitMatch` змушений чекати на підняття ще одного JVM-контейнера, що додає секунди до загального часу відповіді і наближає запит до фронтенд-таймауту (`AbortSignal.timeout(30000)`).
- **Єдиний споживач:** `POST /internal/v1/calculate-rating` викликається виключно з `match-analytics-service` (`RankCalculatorClient`). Фронтенд і `roster-service` напряму до нього не звертаються.
- **Мінімальний обсяг логіки:** уся доменна логіка `rank-calculator-service` зводиться до чистої функції в пам'яті без власного стану чи бази даних.

### Архітектурна гіпотеза (Варіант Б — Злиття)

Об'єднання stateless-сервісу `rank-calculator-service` із `match-analytics-service` (перенесення `RatingPolicy` як внутрішнього доменного компонента в `match-analytics-service`) усуне зайвий синхронний HTTP-виклик `POST /internal/v1/calculate-rating`, зменшить затримку (latency) при збереженні матчу та прибере каскадний холодний старт (Cold Start) третього контейнера в Google Cloud Run без втрати бізнес-функціональності.

### Архітектурний аналіз (4 критерії)

#### 1. DDD Bounded Contexts та темп змін (Volatility)
- **Спільний контекст і мова:** Розрахунок зміни рейтингу (`deltaRR`, `tierStatus`) є безпосередньою частиною події завершення матчу в контексті Match Analytics. Обидва компоненти оперують однаковими поняттями (`isWin`, `roundMargin`, `kills`, `deaths`, `assists`, `combatScore`, `isAfk`).
- **Спільний темп змін:** Будь-яка зміна вхідних параметрів матчу (наприклад, додавання нового параметра статистики гравця) вимагає одночасного оновлення `SubmitMatchCommand` у `match-analytics-service` та `RankCalculationRequest` у `rank-calculator-service`. Наявність мережевої межі між ними створює ефект *розподіленого моноліту* — їх доводиться змінювати й релізити разом.

#### 2. Модель масштабованості Scale Cube (осі X, Y, Z)
- **Вісь X (клонування інстансів):** Після злиття `match-analytics-service` так само масштабується горизонтально в Cloud Run (`max-instances=3`). Обчислення `RatingPolicy` займає мікросекунди CPU і не створює навантаження, яке потребувало б окремого пулу інстансів.
- **Вісь Y (функціональний поділ):** Поділ між `roster-service` (керування складами) та `match-analytics-service` (аналітика матчів і рейтинг) зберігається — це справді різні Bounded Contexts із різним навантаженням і різними БД. Натомість поділ по осі Y між `match-analytics-service` і `rank-calculator-service` на поточному етапі є передчасним.
- **Вісь Z (шардування даних):** Не зачіпається, оскільки `rank-calculator-service` не має бази даних і не зберігає стану.

#### 3. Мережеві витрати, відмовостійкість та холодний старт
- **Мережеві витрати:** Кількість синхронних внутрішніх HTTP-викликів у `submitMatch()` зменшується з **3 до 2** (прибирається `POST /internal/v1/calculate-rating`, а також зникає потреба в HTTP-серіалізації/десеріалізації JSON для `RankCalculationRequest` / `RankCalculationResponse`).
- **Холодний старт (`min-instances=0`):** Усувається каскадний холодний старт третього JVM-контейнера. Користувач відчуває затримку лише від `roster-service` та `match-analytics-service` (які вже прогріваються через `prewarmCloudServices()` на фронтенді).
- **Відмовостійкість:** Зникає цілий клас часткових мережевих відмов (timeouts, 502/503 при пробудженні, вичерпання спроб `@Retryable`) на шляху розрахунку рейтингу.

#### 4. Когнітивне навантаження та операційна складність
- **Модулі та деплой:** Кількість розгорнутих сервісів у Cloud Run скорочується з 3 до 2. Спрощується конвеєр деплою (Phase 1 більше не потребує попереднього розгортання `rank-calculator-service`, зникає env-змінна `RANK_URL` / `rank.calculator.url`).
- **Бази даних:** Кількість баз даних у Neon залишається незмінною — 2 (`roster_db`, `analytics_db`), адже `rank-calculator-service` не мав власної БД.
- **Підтримка кодом:** Замість підтримки HTTP-клієнта (`RankCalculatorClient`), DTO-обгорток та валідації на двох кінцях мережі, команда підтримує один локальний інтерфейс `RatingPolicy` всередині `match-analytics-service`, що легко тестується звичайними unit-тестами без MockServer чи Testcontainers.

---

## Рішення (Decision)

### 1. Нові межі сервісів
Система переходить від трисервісної до **двосервісної архітектури**:
- **`roster-service` (`8080`, `roster_db`)** — без змін; відповідає за життєвий цикл ростеру (`DRAFT` → `LOCKED` → `ARCHIVED`) та HAL-посилання `_links`.
- **`match-analytics-service` (`8081`, `analytics_db`)** — поглинає функціональність розрахунку рейтингу. Окремий сервіс `rank-calculator-service` виводиться з експлуатації (decommissioned).

### 2. Контракти взаємодії та внутрішня структура
- **Зовнішній контракт (без змін):** Публічний ендпоінт `POST /api/v1/matches/submit` та формат відповіді `MatchSubmissionResponse(matchId, deltaRR, tierStatus)` залишаються ідентичними; фронтенд (`SPA`) і `roster-service` не потребують жодних змін.
- **Внутрішній контракт (видалення HTTP):**
  - Видаляється `RankCalculatorClient` із `match-analytics-service`.
  - Видаляється ендпоінт `POST /internal/v1/calculate-rating` та `RankController`.
- **Локальна інтеграція через Hexagonal Architecture & DI:**
  - Інтерфейс `RatingPolicy` переноситься в доменний шар `match-analytics-service` (`ua.cdu.edu.fotius.fspm.valorant.analytics.domain.service` або `domain.policy`).
  - Реалізація політики розрахунку реєструється як `@Singleton` bean (`jakarta.inject.Singleton`) із конфігурованими вагами в `application.yml` (замість статичного `RatingPolicy::defaultCompetitivePolicy`) та інжектується у `MatchApplicationService` через конструктор (`@Inject`).

### 3. Зберігання даних
- Патерн **Database-per-Service** повністю зберігається: `roster_db` належить лише `roster-service`, `analytics_db` — лише `match-analytics-service`.
- Міграція схеми БД не потрібна, оскільки `rank-calculator-service` був stateless.

### 4. Умови зворотного виділення (Re-extraction Trigger)
Повернення до окремого `rank-calculator-service` буде виправданим лише за появи хоча б однієї з умов:
1. Алгоритм розрахунку MMR/RR перетвориться на ресурсомістку ML-модель або зовнішній сервіс, що потребує GPU / іншого стеку (наприклад, Python) і незалежного масштабування по осі X.
2. З'являться інші незалежні споживачі розрахунку рейтингу (окрім `match-analytics-service`).
3. Політика рейтингу почне вимагати власної БД історії сезонів/рангів або окремого темпу релізів від іншої команди.

---

## Наслідки (Trade-offs)

### Переваги (+)
- **Нижча затримка (Latency):** Усунення 1 синхронного HTTP-виклику та JSON-серіалізації на кожному `POST /api/v1/matches/submit`.
- **Відсутність каскадного Cold Start:** На 1 JVM-контейнер менше в Cloud Run при `min-instances=0`.
- **Вища відмовостійкість:** Розрахунок `deltaRR` виконується в пам'яті процесу і не може впасти через мережевий таймаут або недоступність сусіднього контейнера.
- **Простіший деплой та конфігурація:** Менше Jib-образів, менше env-змінних (`RANK_URL` більше не потрібен), швидший CI/CD.
- **Збереження чистоти домену:** Завдяки інтерфейсу `RatingPolicy` та `jakarta.inject` логіка рейтингу залишається ізольованою всередині модуля і за потреби може бути знову винесена в окремий сервіс без переписування `MatchApplicationService`.

### Компроміси та мінуси (-)
- **Втрата незалежного релізу формули рейтингу:** Зміна коефіцієнтів або логіки `RatingPolicy` тепер вимагає перезбірки та редеплою всього `match-analytics-service` (частково пом'якшується винесенням ваг у `application.yml` / env-змінні).
- **Зв'язане масштабування:** Якщо в майбутньому розрахунок рейтингу стане CPU-інтенсивним, його не можна буде масштабувати окремо від прийому матчів без зворотного розділення сервісів.
- **Оновлення документації та інфраструктури:** Потрібно оновити `Makefile`, `docker-compose.yml` та діаграми в `docs/02-cloud-architecture.md`, щоб видалити згадки про порт `8082` та `rank-calculator-service`.
