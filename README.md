<p align="center">
  <img src="docs/assets/autolog-banner.svg" width="100%" alt="AutoLog — журнал обслуживания автомобиля для Android. Honda Accord из демо-гаража, пробег 125 400 км.">
</p>

<p align="center">
  <a href="#демо-гараж">Демо-гараж</a> ·
  <a href="#запуск">Запуск</a> ·
  <a href="docs/architecture.md">Архитектура</a> ·
  <a href="docs/data-model.md">База данных</a> ·
  <a href="docs/team.md">Команда</a>
</p>

**AutoLog** хранит историю каждого автомобиля отдельно. Владелец видит, когда менял масло, какой тогда был пробег и сколько стоила работа. Из карточки машины можно открыть заказ-наряд и сверить сумму с расходами за месяц.

## Демо-гараж

В сборке из `main` нажмите **«Посмотреть демо-гараж»** на экране входа. Для демо не нужны регистрация, интернет и ключи Supabase.

| Машина | Что посмотреть |
| :--- | :--- |
| **Honda Accord** | Откройте расходы за ноябрь. Замена масла и фильтра за 4 500 ₽ вместе с парковкой за 150 ₽ дают **4 650 ₽**. В [заказе-наряде](https://github.com/sdato26/AutoLog/blob/main/output/pdf/demo-service-order.pdf) видна стоимость материалов и работы. |
| **LADA Vesta** | Нажмите **«Записать ТО»**, внесите замену свечей и переключитесь на Honda. Запись останется только у Vesta до выхода из демо. |

В личном гараже записи сохраняются в Supabase. [Сценарий проверки с тестовым аккаунтом](https://github.com/sdato26/AutoLog/blob/main/docs/demo.md)

## Запуск

```sh
git clone --branch main https://github.com/sdato26/AutoLog.git
cd AutoLog
```

Откройте проект в Android Studio с установленным Android SDK 37. Выберите модуль `app` и нажмите **Run**. Подойдёт эмулятор или телефон с Android 8.0 и выше.

В [`develop`](https://github.com/sdato26/AutoLog/tree/develop) находится рабочая версия клиента. Для личного гаража укажите `SUPABASE_URL` и `SUPABASE_PUBLISHABLE_KEY` в корневом `local.properties`. [Настройка подключения](https://github.com/sdato26/AutoLog/blob/main/docs/integration.md#подключение-android-к-стенду)

## Как устроен проект

- [**Android**](app/src/main) · Kotlin и Jetpack Compose. Экраны гаража и истории получают данные через ViewModel и Repository.
- [**Supabase**](supabase) · Auth управляет сессией. PostgreSQL хранит журнал, а политики RLS ограничивают доступ к записям владельца. PDF лежат в закрытом хранилище.
- [**VIN**](https://github.com/sdato26/AutoLog/blob/main/docs/vin-coverage.md) · Сервер запрашивает характеристики машины у провайдера. Если данных не хватает, в `develop` машину можно добавить вручную.
- [**Напоминания**](https://github.com/sdato26/AutoLog/blob/main/docs/service-reminders.md) · Сервер считает срок следующего ТО по дате и пробегу. Процент показывает, какая часть интервала прошла. Приложение не измеряет износ деталей.

<details>
<summary><strong>Как запустить проверки</strong></summary>

Для сборки APK из терминала на macOS или Linux выполните `sh gradlew :app:assembleDebug`, на Windows — `gradlew.bat :app:assembleDebug`.

Для проверки серверных функций нужны Node.js 24 и npm. Тесты используют примеры ответов VIN-сервисов.

```sh
npm ci
npm run edge:check
npm run edge:test
```

[Проверки базы и прав доступа](supabase/README.md) запускаются в локальном Supabase через Docker.

</details>

## Команда

[Дима](https://github.com/Nebezdnayabezdna) разрабатывает Android-приложение. [Давид](https://github.com/sdato26) отвечает за базу данных, серверные функции и интеграцию с VIN-сервисами. Вместе проверяем, что каждый пользователь видит только свои машины и записи.

[Задачи первой версии](docs/mvp.md) · [Контракт API](docs/integration.md) · [План работ](docs/roadmap.md) · [История изменений](https://github.com/sdato26/AutoLog/pulls?q=is%3Apr+is%3Amerged) · [Как работаем с Git](CONTRIBUTING.md)
