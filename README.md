# EcoControl Android

Початковий Android-застосунок для EcoFlow DELTA 3 Classic.

## Поточна версія 0.1.0
- Kotlin + Jetpack Compose.
- Український інтерфейс, темна тема.
- Цільова версія Android 14 (API 34), мінімальна Android 8.0 (API 26).
- Пошук BLE-пристроїв із назвами EcoFlow / DELTA / EF-.

**Важливо:** це перший технічний етап — виявлення BLE-пристроїв. Застосунок поки не читає телеметрію станції та не надсилає команди. UUID сервісів/характеристик, формат пакетів, автентифікацію й підтвердження команд DELTA 3 Classic потрібно перевірити на реальному пристрої. Показники не підставляються й не симулюються.

## Збірка
Потрібні JDK 17, Android SDK 35 та Gradle 8.9:
```bash
gradle --no-daemon assembleDebug
```
APK: `app/build/outputs/apk/debug/app-debug.apk`.

GitHub Actions збирає debug APK після push у `main` або вручну через Actions → Android APK → Run workflow.
