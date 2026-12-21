# FourPDA+

Неофициальный Android-клиент 4PDA. Новый проект на Kotlin и Jetpack Compose с отдельным пакетом `io.github.shurshick.fourpdaplus`. Его можно установить рядом с ForPDA.

**Статус — ранняя разработка.** Доступны гостевое чтение форума и новостей, история тем, скачивание вложений и диагностика сети. После входа открывается серверное «Избранное» с настройками подписки. Есть QMS, упоминания, профиль, история репутации и список администрации. Фоновые уведомления настраиваются в приложении. Заметки хранятся локально, поддерживают ссылки на темы и сообщения, импорт и экспорт копий SQLite ForPDA. Поиск и редактор используют штатные страницы форума. Штатная форма входа с капчей находится в разделе «Аккаунт 4PDA». Точное покрытие и результаты проверок указаны в [матрице паритета](docs/PARITY.md) и [журнале проверок](docs/TESTING.md).

[Скачать тестовый APK 0.7.0-dev](https://github.com/shurshick/FourPDA-plus/releases/download/v0.7.0-dev/FourPDA-plus-0.7.0-dev.apk). Минимальная версия для этой сборки — Android 7.0.

## Сборка

Нужны JDK 17, Android SDK Platform 37.1 и Build Tools 36.0.0. Gradle 9.9.4 загружается через wrapper с проверкой SHA-256.

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
.\gradlew.bat :app:connectedDebugAndroidTest
```

APK лежит в `app/build/outputs/apk/debug/`. DataStore и Room используют приватное хранилище нового пакета. Код и инструкции по архитектуре описаны в [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

## Источники

Проект распространяется по Apache-2.0. Поведение исходного клиента проверяется по [ForPDA](https://github.com/slartus/4pdaClient-plus) Артёма Слинкина и [рабочему форку](https://github.com/shurshick/4pdaClient-plus/tree/modernization). Источник включённого каталога указан в [NOTICE](NOTICE).
