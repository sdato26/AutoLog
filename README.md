<p align="center">
  <img src="docs/assets/autolog-banner.svg" alt="AutoLog — цифровая история вашего автомобиля" width="100%">
</p>

<p align="center">
  <img src="https://img.shields.io/badge/платформа-Android-3DDC84?style=flat-square&amp;logo=android&amp;logoColor=white" alt="Android">
  <img src="https://img.shields.io/badge/язык-Kotlin-7F52FF?style=flat-square&amp;logo=kotlin&amp;logoColor=white" alt="Kotlin">
  <img src="https://img.shields.io/badge/UI-Jetpack_Compose-4285F4?style=flat-square&amp;logo=jetpackcompose&amp;logoColor=white" alt="Jetpack Compose">
  <img src="https://img.shields.io/badge/данные-Supabase-3ECF8E?style=flat-square&amp;logo=supabase&amp;logoColor=white" alt="Supabase">
  <img src="https://img.shields.io/badge/статус-интеграция_MVP-95A4BD?style=flat-square" alt="Интеграция MVP">
</p>

<p align="center">
  <strong>Автомобили, пробег, обслуживание, расходы и документы — в одном журнале.</strong>
</p>

<p align="center">
  <a href="docs/mvp.md">Границы MVP</a> ·
  <a href="docs/architecture.md">Архитектура</a> ·
  <a href="docs/team.md">Команда</a> ·
  <a href="docs/roadmap.md">План работ</a> ·
  <a href="https://github.com/sdato26/AutoLog/issues">Задачи</a>
</p>

## О проекте

**AutoLog** — учебный проект двух разработчиков: Android-приложение для самостоятельного учёта обслуживания автомобиля. Пользователь добавляет машину по VIN, фиксирует пробег и выполненные работы, учитывает расходы и сохраняет PDF-документы.

История остаётся у владельца независимо от того, в каком сервисе обслуживается автомобиль. Приложение использует введённые данные и не определяет фактический износ деталей.

> **Проверяем интеграцию с Android.** Серверные операции первой версии реализованы. На общем стенде доступны исправление и удаление показаний. Перед защитой нужно пройти весь сценарий в одной сборке на телефоне и проверить доступ с двух аккаунтов.
>
> Сервер поддерживает [ручное добавление с VIN или без него](docs/manual-car.md) и [приватные фотографии машин](docs/car-photos.md). В Android эти сценарии требуют отдельной проверки.
>
> [Демонстрация гаража](docs/demo.md) · [Контракт Android](docs/integration.md) · [Какие VIN распознаём](docs/vin-coverage.md)

## Сценарий первой версии

**Регистрация → VIN → подтверждение автомобиля → пробег → обслуживание и расходы → документы.**

| Возможность | Что получает пользователь |
| :--- | :--- |
| Аккаунт | Регистрация, вход, выход и сохранение сессии |
| Гараж | Несколько автомобилей, характеристики по VIN и госномер |
| Пробег | История, исправление показаний и пересчёт текущего пробега |
| Обслуживание | Записи о ТО и ремонтах с датой, пробегом и стоимостью |
| Расходы | Отдельные затраты с категорией, суммой и датой |
| Документы | PDF-файлы, связанные с конкретным автомобилем |
| Личные данные | Доступ только к своим автомобилям и записям |

Отдельно от [основного сценария MVP](docs/mvp.md) сервер рассчитывает [сроки обслуживания](docs/service-reminders.md) по пробегу и дате. Владелец может уточнить интервалы из шаблонов. Подсветку и системные уведомления предстоит подключить в Android.

## Архитектура

```mermaid
flowchart LR
    A[Android · Kotlin / Compose] --> B[Supabase Auth]
    A --> C[Data API · PostgreSQL / RLS]
    A --> D[Private Storage · PDF]
    A --> E[Edge Functions]
    E --> F[Внешний VIN API]
    E --> C
    E --> D
```

Supabase предоставляет авторизацию, PostgreSQL, доступ к данным и файловое хранилище. Ограничения БД и RLS обеспечивают правила доступа; Edge Functions нужны для VIN-интеграции и операций, затрагивающих БД и файлы.

[Как сервер проверяет VIN, пересчитывает пробег и удаляет документы](docs/architecture.md)

## Как делим работу

| Направление | Ответственный | Зона работы |
| :--- | :--- | :--- |
| Android | [Дима · @Nebezdnayabezdna](https://github.com/Nebezdnayabezdna) | UI/UX, Compose, навигация, ViewModel, Repository, клиентские модели, интеграция с Supabase |
| Данные и бизнес-правила | [Давид · @sdato26](https://github.com/sdato26) | PostgreSQL, миграции, Auth, RLS, Storage, Edge Functions, VIN и контракт данных |
| Интеграция | Оба | Пользовательские сценарии, согласование полей и ошибок, проверка готовой функции |

Каждая функция проходит обе стороны: сначала согласуем контракт, затем независимо реализуем данные и клиент, после чего проверяем общий сценарий. Детали — в [распределении обязанностей](docs/team.md).

## Структура репозитория

```text
AutoLog/
├── app/                   # Android-приложение на Kotlin и Compose
├── supabase/
│   ├── config.toml        # Локальное окружение Supabase
│   ├── migrations/        # SQL-миграции, ограничения и RLS
│   ├── functions/         # Edge Functions для VIN, машин, фото и PDF
│   └── tests/             # pgTAP и HTTP-сценарии с двумя аккаунтами и гостем
├── docs/
│   ├── assets/            # Оформление репозитория
│   ├── mvp.md             # Сценарии и границы первой версии
│   ├── architecture.md    # Компоненты и ключевые решения
│   ├── team.md            # Ответственность и порядок интеграции
│   ├── data-model.md      # Схема, ограничения и матрица доступа
│   ├── integration.md     # Запросы, ответы и ошибки для Android
│   └── roadmap.md         # Этапы и критерии готовности
├── .github/               # Шаблоны задач и pull request
├── package.json           # Supabase CLI и команды разработки
└── CONTRIBUTING.md        # Правила совместной работы
```

## Начало работы

Для совместной разработки клонируйте `develop` с аккаунта, которому выдан доступ. Ветки задач объединяем с `develop` через PR. В `main` выпускаем проверенные релизы.

```bash
git clone --branch develop https://github.com/sdato26/AutoLog.git
cd AutoLog
```

**Android.** Откройте корень проекта в Android Studio. Укажите URL и публичный ключ Supabase в `local.properties` по [инструкции](docs/integration.md#подключение-android-к-стенду). Для [демонстрации гаража](docs/demo.md) используйте отдельный тестовый аккаунт.

**Сервер.** Для проверки функций нужны Node.js 24+ и npm. Тесты имитируют ответы VIN-провайдеров и не расходуют кредиты.

```sh
npm ci
npm run edge:check
npm run edge:test
```

С Docker можно [поднять локальный Supabase](supabase/README.md#проверка-всего-сценария) и выполнить `npm run test:acceptance`. Контрольная сумма в гараже за ноябрь составляет **4 650 ₽** с учётом одного ТО и парковки.

## Документация

| Документ | Для чего нужен |
| :--- | :--- |
| [MVP](docs/mvp.md) | Что именно должно работать в первой версии |
| [Архитектура](docs/architecture.md) | Как взаимодействуют Android и Supabase |
| [Команда](docs/team.md) | Кто реализует каждую часть и как согласуются изменения |
| [Модель данных](docs/data-model.md) | Сущности, поля, связи и ограничения |
| [Интеграция](docs/integration.md) | Операции, форматы и ожидаемые ошибки |
| [Напоминания о ТО](docs/service-reminders.md) | Шаблоны, запросы Android, приоритеты подсветки и подтверждение показа |
| [План работ](docs/roadmap.md) | Порядок реализации и критерии готовности |
| [Совместная работа](CONTRIBUTING.md) | Ветки, коммиты и pull request |

---

<p align="center"><sub>AutoLog · учебный проект · Android + Supabase</sub></p>
