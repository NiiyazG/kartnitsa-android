# Картница — Android MVP

## 1. Objective
Нативное Android-приложение для офлайн-хранения дисконтных, бонусных, клубных, музейных, парковых, транспортных и других пластиковых карт. Успех: пользователь может создать, найти, показать код, изменить и удалить карту; данные остаются после перезапуска; debug APK собирается локально.

## 2. Assumptions
- Один пользователь, без регистрации и облачной синхронизации.
- Данные хранятся только на устройстве.
- Минимальная версия Android 8.0 (API 26), target/compile API 35.
- Интерфейс на русском языке, Material 3, светлая и тёмная темы.
- Номер карты считается чувствительным: скрыт в списке, полностью показывается только в деталях.
- Фото выбираются через системный Photo Picker/документ-пикер; приложение не требует широкого доступа к хранилищу.
- В MVP код генерируется из введённого номера в форматах CODE_128, EAN_13, QR_CODE; сканирование камерой не входит в MVP.

## 3. MVP Scope
1. Список карт с поиском, фильтром категории и избранным.
2. Добавление/редактирование: название, организация, категория, номер, формат кода, заметка, цвет, фото лицевой/обратной стороны.
3. Экран карты: крупный штрихкод/QR, номер, заметка, фото.
4. Удаление с подтверждением и Undo через Snackbar.
5. Локальное хранение Room.
6. Экспорт/импорт резервной копии JSON через Storage Access Framework. Импорт валидирует схему, размер и значения.
7. Empty/error states и базовая accessibility.

## 4. Not Doing
Аккаунты, облако, геолокация, платежи, NFC-эмуляция транспортных/банковских карт, камера-сканер, аналитика, реклама.

## 5. Architecture & Dependencies
Single-activity Compose + Navigation Compose; MVVM; repository; Room; Kotlin coroutines/Flow; ZXing core для bitmap-кодов; DataStore только если реально нужен для настроек.

Dependency graph:
Room schema → DAO/repository → ViewModel flows/actions → Compose screens/navigation
Validation → editor + import → persistence
Card number → barcode encoder → detail screen
SAF URI handling → editor photos / backup service → UI launchers

## 6. Commands
- Build: `./gradlew assembleDebug`
- Unit test: `./gradlew testDebugUnitTest`
- Lint: `./gradlew lintDebug`

## 7. Vertical Slices
1. Project shell + theme + navigation + Room data model.
2. Create/list/search/filter/favorite cards.
3. Detail/barcode + edit/delete/undo.
4. Photo URI persistence + backup export/import.
5. Tests, accessibility, hardening and docs.

## 8. Validation & Edge Cases
- Required: nonblank card name and number; trimmed; title max 80, organization 80, number 128, note 1000.
- EAN-13 accepts exactly 13 digits and validates checksum. CODE_128/QR reject blank/oversize data.
- Unknown/imported enum values rejected with actionable error.
- Import max 2 MiB and max 5000 cards; duplicate IDs replaced transactionally only after full-file validation.
- Empty database/search/filter states shown.
- Fast repeated save disabled while saving; destructive actions confirm.
- Avoid logging card numbers, notes and URI data.

## 9. Three-Tier Boundaries
Always: validate at boundaries, local/offline-first, no sensitive logs, tests/build/lint before delivery.
Ask first: cloud sync, auth, analytics, camera, new sensitive categories.
Never: bank-card security codes/PINs, secrets in VCS, unsafe file paths, cleartext networking, broad storage permissions.

## 10. Risk Map
1. Android/Gradle dependency compatibility and unavailable network/cache.
2. Persisted photo URI permissions can be revoked; UI must tolerate inaccessible images.
3. Invalid barcode data/import payload can crash encoders or corrupt storage; strict validation and atomic import required.

## 11. Testing
Unit tests for validation, EAN-13 checksum, backup codec/limits, repository/DAO where practical. Compose/UI semantics should have content descriptions and minimum touch targets. Build, unit tests and lint are release gates.
