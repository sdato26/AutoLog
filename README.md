<p align="center">
  <img src="docs/assets/autolog-banner.svg" alt="AutoLog — цифровая история вашего автомобиля" width="100%">
</p>

<p align="center">
  <img src="https://img.shields.io/badge/платформа-Android-3DDC84?style=flat-square&amp;logo=android&amp;logoColor=white" alt="Android">
  <img src="https://img.shields.io/badge/язык-Kotlin-7F52FF?style=flat-square&amp;logo=kotlin&amp;logoColor=white" alt="Kotlin">
  <img src="https://img.shields.io/badge/UI-Jetpack_Compose-4285F4?style=flat-square&amp;logo=jetpackcompose&amp;logoColor=white" alt="Jetpack Compose">
  <img src="https://img.shields.io/badge/данные-Supabase-3ECF8E?style=flat-square&amp;logo=supabase&amp;logoColor=white" alt="Supabase">
  <img src="https://img.shields.io/badge/статус-разработка_MVP-95A4BD?style=flat-square" alt="Разработка MVP">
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

> На общем стенде Supabase проверили вход, расшифровку VIN, сохранение машины с первым показанием, загрузку и скачивание приватного PDF, удаление документа и машины с историей. Для проверки из Android подготовлены демонстрационные данные и заказ-наряд. [Сценарий и команда запуска](docs/demo.md) · [Подключение и примеры запросов](docs/integration.md)

## Сценарий первой версии

**Регистрация → VIN → подтверждение автомобиля → пробег → обслуживание и расходы → документы.**

| Возможность | Что получает пользователь |
| :--- | :--- |
| Аккаунт | Регистрация, вход, выход и сохранение сессии |
| Гараж | Несколько автомобилей, характеристики по VIN и госномер |
| Пробег | Текущее значение и история показаний |
| Обслуживание | Записи о ТО и ремонтах с датой, пробегом и стоимостью |
| Расходы | Отдельные затраты с категорией, суммой и датой |
| Документы | PDF-файлы, связанные с конкретным автомобилем |
| Личные данные | Доступ только к своим автомобилям и записям |

Уведомления и регламентные напоминания относятся к следующим версиям. Полный список ограничений — в [описании MVP](docs/mvp.md).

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

Подробности и обоснование решений — в [архитектуре](docs/architecture.md). Схема представляет целевую систему; её компоненты будут добавляться поэтапно.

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
├── app/                   # Место для Android-модуля
├── supabase/
│   ├── config.toml        # Локальное окружение Supabase
│   ├── migrations/        # SQL-миграции, ограничения и RLS
│   ├── functions/         # Будущие Edge Functions
│   └── tests/             # pgTAP: ограничения и доступ A/B/гостя
├── docs/
│   ├── assets/            # Оформление репозитория
│   ├── mvp.md             # Сценарии и границы первой версии
│   ├── architecture.md    # Компоненты и ключевые решения
│   ├── team.md            # Ответственность и порядок интеграции
│   ├── data-model.md      # Проект схемы данных
│   ├── integration.md     # Черновик контракта для Android
│   └── roadmap.md         # Этапы и критерии готовности
├── .github/               # Шаблоны задач и pull request
├── package.json           # Supabase CLI и команды разработки
└── CONTRIBUTING.md        # Правила совместной работы
```

## Начало работы

Клонируйте репозиторий с аккаунта, которому выдан доступ:

```bash
git clone https://github.com/sdato26/AutoLog.git
cd AutoLog
```

1. Прочитайте [MVP](docs/mvp.md) и [распределение работы](docs/team.md).
2. Согласуйте [модель данных](docs/data-model.md) и [контракт интеграции](docs/integration.md).
3. Возьмите задачу из [плана](docs/roadmap.md) и создайте отдельную ветку по [правилам Git](CONTRIBUTING.md).

Android-проект открывается из корня репозитория. Для локальной БД нужны Node.js 24+ и запущенный Docker. [Окружение Android](app/README.md) · [Запуск и проверка Supabase](supabase/README.md)

## Документация

| Документ | Для чего нужен |
| :--- | :--- |
| [MVP](docs/mvp.md) | Что именно должно работать в первой версии |
| [Архитектура](docs/architecture.md) | Как взаимодействуют Android и Supabase |
| [Команда](docs/team.md) | Кто реализует каждую часть и как согласуются изменения |
| [Модель данных](docs/data-model.md) | Сущности, поля, связи и ограничения |
| [Интеграция](docs/integration.md) | Операции, форматы и ожидаемые ошибки |
| [План работ](docs/roadmap.md) | Порядок реализации и критерии готовности |
| [Совместная работа](CONTRIBUTING.md) | Ветки, коммиты и pull request |

---

<p align="center"><sub>AutoLog · учебный проект · Android + Supabase</sub></p>
