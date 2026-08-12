# Картница — Android MVP

## 1. Objective
Нативное Android-приложение для офлайн-хранения дисконтных, бонусных, клубных, музейных, парковых, транспортных и других пластиковых карт. Успех: пользователь может создать, найти, показать код, изменить и удалить карту; данные остаются после перезапуска; debug APK собирается локально.

## 2. Assumptions
- Один пользователь, без регистрации и облачной синхронизации.
- Данные хранятся только на устройстве.
- Минимальная версия Android 8.0 (API 26), target/compile API 35.
- Интерфейс на русском языке, Material 3, светлая и тёмная темы.
- Номер карты считается чувствительным: скрыт в списке, полностью показывается только в деталях.
- Фото выбираются через системный документ-пикер или снимаются камерой во внутренний каталог приложения; широкого доступа к хранилищу нет.
- Код вводится вручную или локально сканируется камерой в форматах CODE_128, EAN_13, QR_CODE.

## 3. MVP Scope
1. Список карт с поиском, фильтром категории, избранным, миниатюрой лицевой стороны и датой создания.
2. Добавление/редактирование: название, организация, категория, номер, формат кода, заметка, цвет, фото лицевой/обратной стороны.
3. Экран карты: крупный штрихкод/QR, номер, заметка, фото.
4. Удаление с подтверждением и Undo через Snackbar.
5. Локальное хранение Room.
6. Экспорт/импорт резервной копии JSON через Storage Access Framework. Импорт валидирует схему, размер и значения.
7. Empty/error states и базовая accessibility.

## 4. Not Doing
Аккаунты, облако, геолокация, платежи, NFC-эмуляция транспортных/банковских карт, аналитика, реклама.

## 5. Architecture & Dependencies
Single-activity Compose + Navigation Compose; MVVM; repository; Room; Kotlin coroutines/Flow; ZXing core для bitmap-кодов; DataStore только если реально нужен для настроек.

Dependency graph:
Room schema → DAO/repository → ViewModel flows/actions → Compose screens/navigation
Validation → editor + import → persistence
Card number → barcode encoder → detail screen
SAF/FileProvider URI handling → editor photos / list thumbnails / backup service → UI launchers
Camera permission → offline ZXing scanner / TakePicture contracts → validated editor draft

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
Ask first: cloud sync, auth, analytics, new sensitive categories.
Never: bank-card security codes/PINs, secrets in VCS, unsafe file paths, cleartext networking, broad storage permissions.

## 10. Risk Map
1. Android/Gradle dependency compatibility and unavailable network/cache.
2. Persisted photo URI permissions can be revoked; UI must tolerate inaccessible images.
3. Invalid barcode data/import payload can crash encoders or corrupt storage; strict validation and atomic import required.

## 11. Testing
Unit tests for validation, EAN-13 checksum, backup codec/limits and atomic import; repository/DAO where practical. Boundary cases: exactly 2 MiB / +1 byte, 5000 / 5001 cards, duplicate IDs, conflict with DB, invalid last record, invalid CODE_128, inaccessible URI and deleted detail ID. Compose/UI semantics must have labels/content descriptions and 48dp touch targets. Build, unit tests and lint are release gates.

## 12. Data, privacy and lifecycle contracts
- Room schema v1 exports its schema; future versions require explicit migrations. Destructive migration is forbidden.
- Android Auto Backup is disabled. No analytics/crash SDK/network permission. Sensitive values and URIs are never logged, copied automatically or shown in notifications.
- Room is not encrypted in MVP; README and first export action disclose that local DB and exported JSON are plaintext. The app is not intended for bank PIN/CVV or payment credentials.
- Detail/editor windows use `FLAG_SECURE` to keep full numbers/barcodes out of screenshots and Recent Apps; list/accessibility exposes only masked numbers.
- Photos use `image/*` SAF selection with persistable read permission or `TakePicture` into an internal `FileProvider` URI. Images are deliberately excluded from portable JSON v1; backup retains card metadata and sets photo fields to null. Revoked or unavailable URIs render a recoverable placeholder. Decoding is delegated to Coil with bounded list/detail sizes. Cancelled/replaced app-owned captures are cleaned up; external documents are never deleted.
- `CAMERA` is a runtime permission used only after an explicit scan/photo action. ZXing camera scanning is local and allowlisted to CODE_128, EAN_13 and QR_CODE; results pass the same length/checksum/encoding validation as manual entry. No `INTERNET` or broad-storage permission is added.
- Replacing/deleting a card removes only its DB URI reference; the app never deletes a user-owned external document.

## 13. Backup Schema v1 and import policy
Top-level DTO is `{version:1, exportedAt:Long, cards:[...]}`. Each card has numeric positive `id`, required trimmed `name` and `number`, optional `organization`/`note`, allowlisted `category` and `codeFormat`, opaque ARGB `color:Long`, `favorite:Boolean`, and timestamps. Unknown fields, missing fields, wrong types, duplicate/non-positive IDs and invalid values reject the entire file.

Export is UTF-8 plaintext JSON and displays a sensitivity warning. Photos/URI fields are not exported. Import is **merge by ID**: a valid imported ID replaces the same local ID; unrelated local cards remain. Duplicate IDs inside one file are invalid. The complete payload is read with a strict 2 MiB byte cap, decoded and domain-validated before one Room transaction; maximum 5000 cards. Any error/cancellation before transaction leaves the DB unchanged; DB writes are serialized by the repository mutex. No partial success.

## 14. Barcode, query and state contracts
- Search is case-insensitive over name, organization and number; category, favorite and search filters combine with AND. Sort: favorite first, then updated timestamp descending. Query/filter work off-main; no photos or barcode bitmaps are built for list rows.
- CODE_128 accepts trimmed printable ISO-8859-1 text without controls and is preflight-encoded; QR uses UTF-8; EAN-13 is 13 digits with checksum. Encoder failures become an inline error, never a crash.
- Save is single-flight in the ViewModel and repository. Delete is immediate with a full entity snapshot; Undo restores it transactionally. Detail/editor missing IDs show a not-found state and navigate safely. Editor state uses `SavedStateHandle` for process recreation; Back with dirty data requests confirmation.
