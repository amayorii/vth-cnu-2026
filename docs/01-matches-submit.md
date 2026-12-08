# Activity Diagram: `POST /api/v1/matches/submit`

UML Activity Diagram із доріжками (Swim Lanes) для POST /matches/submit

## Діаграма

![Activity Diagram: POST /api/v1/matches/submit](./01-matches-submit.png)

## Вихідний код діаграми (PlantUML)

```plantuml
@startuml
skinparam wrapWidth 130
skinparam padding 3
skinparam ArrowFontSize 10
skinparam ActivityFontSize 11

title POST /api/v1/matches/submit

|Frontend\nSPA|
start
:POST /matches/submit\n(Bearer JWT + body);

|match-analytics-\nservice|
:Перевірка Bearer JWT;
if (JWT валідний?) then ([ні])
  |Frontend\nSPA|
  :401 / 403;
  stop
endif

|match-analytics-\nservice|
:GET /rosters/{id};

|roster-\nservice|
:Пошук ростеру;
if (Знайдено?) then ([ні (404)])
  |Frontend\nSPA|
  :400 ROSTER_NOT_FOUND;
  stop
endif
:Повернення status;

|match-analytics-\nservice|
if (status == ARCHIVED?) then ([так])
  |Frontend\nSPA|
  :409 ARCHIVED;
  stop
endif

if (status != LOCKED?) then ([DRAFT])
  |Frontend\nSPA|
  :400 NOT_LOCKED;
  stop
endif

:POST /internal/v1/\ncalculate-rating;

|rank-calculator-\nservice|
:Розрахунок\ndeltaRR, tierStatus;

|match-analytics-\nservice|
:Match.record(...);
:POST /rosters/{id}/archive;

|roster-\nservice|
:Статус -> ARCHIVED\n(204 No Content);

|match-analytics-\nservice|
:matchRepository.save();

|analytics_db|
:INSERT INTO matches;
if (Успішно?) then ([ні (DB error)])
  |match-analytics-\nservice|
  :Компенсація (Saga):\nPOST /rosters/{id}/unarchive;
  |roster-\nservice|
  :Відкат з ARCHIVED;
  |Frontend\nSPA|
  :500 PERSISTENCE_FAILED;
  stop
endif

|match-analytics-\nservice|
:MatchSubmissionResponse;

|Frontend\nSPA|
:200 OK\n(matchId, deltaRR);
stop
@enduml
```