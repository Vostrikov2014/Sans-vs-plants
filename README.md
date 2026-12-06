# Sans vs Plants

Ты играешь за скелета в синей куртке — Санса. Против тебя — растения: ростки, ловушки, бронированные плеватели и в финале Цветочный король. У тебя одна душа: первое попадание не убивает, а делает тебя сильнее, и тогда начинает играть «Последний вздох». Второе попадание — конец забега.

2D-игра для Android-телефонов на libGDX + Kotlin. Весь контент — спрайты, шрифт и музыка — генерируется кодом при запуске: в репозитории нет ни одного бинарного ассета.

- **Жанр:** bullet-dodge / boss rush, портретная ориентация, одна рука.
- **minSdk:** 26 (Android 8.0), **targetSdk / compileSdk:** 36.
- **ABI:** `arm64-v8a`, `armeabi-v7a`, `x86_64` (эмулятор).
- **Размер APK (release):** 1 000 971 байт (~1,0 МБ) на диске, 52 записи. Внутри: `classes.dex` 876 948 байт и три `libgdx.so` (arm64-v8a 163 888, armeabi-v7a 160 140, x86_64 193 008) — 517 036 байт в несжатом виде.
- **Лицензионная чистота:** механика вдохновлена Undertale, но спрайты, мелодии и паттерны атак — оригинальные, написанные в этом проекте. Никаких ресурсов из Undertale.

---

## 1. Правила боя

### Одна душа и «Последний вздох»

| Событие | Что происходит |
|---|---|
| 0 попаданий | Обычный Санс: скорость 132 ед/с, урон ×1.0 |
| 1-е попадание | **Не смерть.** Включается `LAST_BREATH`: скорость ×1.18, урон ×1.35, шкала внимания заполняется до 100, даётся 2.1 с неуязвимости. Музыка мгновенно переключается на трек «Last Breath» (96 BPM, минор,heartbeat-бит) |
| 2-е попадание | Смерть: `RunState.LOST`, трек GAME_OVER, дроп противников, оверлей «YOUR SOUL SHATTERED» |

Числа живут в одном месте — `GameConfig` (`hitsUntilDeath = 2`, `firstHitSpeedBonus`, `firstHitDamageBonus`, `firstHitInvulnerability`, `firstHitRefillAttention`). Правила покрыты тестами (`LastBreathRuleTest`).

### Кость — оружие первого режима

Метание работает как молот Тора:

1. `wantThrow` → кость вылетает по прицелу со скоростью 250 ед/с, `OUTBOUND`.
2. Пролетев `boneReturnDistance = 118` ед или прождав `boneMaxOutTime = 0.52` с, разворачивается к руке с ускорением 900 ед/с² (макс. 430 ед/с), `RETURNING`.
3. долетела ближе чем на 11 ед → `CAUGHT` и исчезает с поля; иначе `LOST`.

Кость пробивает несколько растений и наносит урон **дважды за бросок**: на вылете и на возврате (`hitOnWayOut` / `hitOnWayBack` — отдельные множества id). Урон белого — 9. Кулдаун броска 0.42 с; нажатие во время кулдауна не копится в «бесплатный» бросок, а сгорает.

Автоприцел выбирает ближайшее живое растение с небольшим приоритетом целей выше Санса; палец-прицел перекрывает его (`input.aimOverride`).

### Второй режим: синий глаз

Переключение — кнопка `MODE`, при заполненной шкале **Attention** (≥ 45 из 100):

- Вход: `attention -= 45`, `hitStop = 0.09`, глаз горит синим, частицы `Effects.modeShift`.
- Во время синего режима шкала тратится 9 ед/с и режим выключается сам на нуле.
- Attention пополняется уроном (0.62 за единицу белого урона, 0.34 — синего) и за убийство (+7).
- Повторное нажатие `MODE` выходит из режима сразу.
- «Последний вздох» заполняет шкалу, но **режим всегда выбирает игрок** — автоматического переключения нет.

В синем режиме кость становится синей: урон 7, но по **неподвижной** цели (`isStationary()`: скорость < 9 ед/с, без телеграфа, не умирает) множитель ×2.6 = 18.2 и стан 0.45 с. Кость, попавшая в неподвижную цель, немедленно переходит в `RETURNING`. Это награда за чтение паттерна противника, а не за удержание кнопки.

### Череп-бластер — способность второго режима

Только в синем режиме, кнопка `SKULL`: цена 18 Attention, кулдаун 1.05 с, максимум 2 черепа на поле. Три фазы:

```
CHARGE 0.50 c  → jawOpen растёт, на 72 % заряда приходит событие BLASTER_CHARGED (cue)
FIRE   0.38 c  → синий луч 9×520 ед, 26 урона, один раз по каждой цели за выстрел
FADE   0.28 c  → череп гаснет и исчезает
```

Луч **сбивает вражеские снаряды** на своей линии (`blasterClearsBullets = true`, +15 очков за сбитый снаряд) — это главное средство выхода из плотных паттернов.

### Растения

| Вид | HP базы | Поведение |
|---|---|---|
| Sprout | 18 | покачивание, веер из 3 семян по 92 ед/с |
| Snapper | 16 | телеграф 0.55 с → рывок 235 ед/с через всё поле, контактный урон |
| Thister | 46 | патрулирование, 4 шипа-стационара под позицию игрока (телеграф 0.62 с) |
| Bud | 8 | медленная homing-мина, взрывается кольцом из 6 семян |
| Flower King | 260 | босс: 5 паттернов, вторая фаза на 50 % HP |

Паттерны босса: сид-ган (8/11 выстрелов), полное кольцо лепестков с изгибом, «лоза» — колонна из 5 сегментов сверху вниз, призыв 2 бутонов, сад шипов вокруг игрока. Паттерны не повторяются два раза подряд; в ярости добавляется 5-й и ускоряются тайминги.

### Волны и счёт

Кампания — 3 волны (`WaveDirector.FINAL_WAVE = 3`), на третьей выходит Цветочный король. После победы — `ENDLESS`: каждые 4 волны возвращается босс, сложность растёт (`hpScale = 1 + 0.34·(wave-1)`).

Очки: за убийство (`scoreFor(kind) × множитель комбо`), за зачистку волны `250 + 120·wave`, за сбитый лучом снаряд 15, за победу в кампании 1500. Комбо живёт 3.4 с и даёт `1 + 0.12·(combo-1) + 0.25·(wave-1)`.

---

## 2. Управление

Тач, портрет, рассчитан на одну руку:

| Зона | Действие |
|---|---|
| Левая часть поля (x ≤ 56 % ширины, y ≥ 56 % высоты) | **Относительный** стик: появляется под пальцем в точке касания, радиус полного отклонения 30 ед, при длинном свайпе якорь переезжает за пальцем («sticky re-centring»), поэтому коротким пальцем легко делать быстрые уклонения |
| `BONE` | Бросок кости (можно удерживать — бросает каждые 0.42 с) |
| `MODE` | Переключение белого/синего режима |
| `SKULL` | Вызвать череп-бластер (только в синем режиме) |
| `⏸` в правом верхнем углу / `Back` | Пауза (оверлей: RESUME / RESTART / MAIN MENU) |

Прицел отдельного пальца не требует: `autoAimAngle()` сам берёт ближайшее живое растение (с приоритетом целей выше Санса). Поле над контролами остаётся открытым, а `BattleInput.aimOverride` используется только тестами.

`touchCancelled` и `hide()` сбрасывают зажтые кнопки — жест, ушедший за край экрана, не оставляет «залипшего» ввода.

Клавиатура (отладка на эмуляторе, безвредна на телефоне): `WASD`/стрелки — движение, `Space`/`J` — кость, `E` — режим, `F`/`R` — череп, `P` — пауза.

---

## 3. Стек

| Слой | Выбор | Почему |
|---|---|---|
| Движок | libGDX 1.14.2, OpenGL ES 2.0 | проверенный, лёгкий, без тяжёлых редакторов; GLES2 работает на всём минSdk 26 |
| Язык | Kotlin 2.2.21, JVM-target 17 | null-безопасность и data class для конфигов |
| Сборка | AGP 8.13.2, Gradle 9.4.1, version catalog | единственный источник версий — `gradle/libs.versions.toml` |
| Тесты | JUnit 5.11.4 (`useJUnitPlatform`) + `junit-platform-launcher` | симуляция чистая — тесты гоняются на JVM без устройства |
| Минификация | R8 (`isMinifyEnabled`, `isShrinkResources`) в release | |
| Хранилище | `SharedPreferences` за интерфейсом `ProgressStore` | без прав, без БД,Records переживают перезапуск |

Нативные библиотеки libGDX лежат в jar-ах с classifier (`gdx-platform:natives-<abi>`) и плоской структурой, поэтому `app/build.gradle.kts` распаковывает каждый ABI в `build/gdx-natives/<abi>` и регистрирует каталог как `jniLibs.srcDir` — иначе `.so` в APK не попадают.

Инструменты: `AndroidApplicationConfiguration` — `useGL30 = false` (GLES2-маршруты), `useImmersiveMode = true`, `renderUnderCutout = true`, `numSamples = 0` (MSAA на пиксельной графике не нужен и дорог на слабых GPU), `useWakelock = true`.

---

## 4. Архитектура

```
core/    BattleSim, Entities, EnemyAi, WaveDirector, GameConfig, Progress
   ↑     чистый Kotlin: ноль импортов com.badlogic.gdx, детерминированный Random
render/  ArtFactory+ArtAtlas, PixelFont, SpriteBrush, BattleRenderer, ParticleField, Backdrop
audio/   AudioEngine (софт-синтез на AudioTrack), MusicLibrary (текстовые паттерны)
ui/      TouchControls, Hud, UiRect
screens/ BaseScreen → TitleScreen / HowToScreen / BattleScreen
platform/GdxProgressStore
SansGame.kt / SansGameActivity.kt  — корень сервисов и точка входа Android
```

Ключевые решения:

- **Симуляция не знает про рендер.** `BattleSim` — конечный автомат (`FIGHTING / BREAK / WON / LOST`) с фиксированными шагами и списком событий. Мир в **y-down** единицах экрана, логическая ширина зафиксирована (`ViewLayout.REFERENCE_WIDTH = 360`), высота выводится из соотношения сторон устройства — поэтому хитбоксы одинаковы на любом телефоне, а интерфейс просто масштабируется.
- **События → презентация.** Каждый кадр `sim.drainEvents()` разбирается в `BattleScreen.handleEvents`: там звук, частицы, `hud.toast`, тряска и вспышки камеры. Никаких прямых вызовов `audio`/`Gdx` из правил боя.
- **Экраны владеют вводом.** `Screen` в libGDX не наследует `InputProcessor`, поэтому `BaseScreen : Screen, InputProcessor` и сам ставит себя в `Gdx.input.setInputProcessor` в `show()`.
- **Переходы через `SansGame.goTo { }`**: `Game.setScreen` вызывает только `hide()`, поэтому уходящий экран освобождается явно (регионы атласа и шрифт общие, а `SpriteBatch`/частицы — нет).
- **Артефакты — одна текстура.** Все спрайты рисуются попиксельно в `Pixmap` при старте и склеиваются в `ArtAtlas`; каждый регион `flip(false, true)`, чтобы y-down мир совпал с координатами текстур. Камеры — `setToOrtho(true, w, h)`.
- **Альфа — straight**, batch на `GL_SRC_ALPHA/GL_ONE_MINUS_SRC_ALPHA`; проход свечения входит в тот же batch с `GL_ONE` (аддитивно) и выходит обратно.
- **Пулы и лимиты:** `ParticleField(340)` частиц, не более 2 активных черепов, переиспользование объектов `Bone`/`Enemy`/`Bullet` через id-счётчик и удаление итератором — чтобы кадр не «прыгал» на дешёвых SoC.
- **Пауза/резюме:** `SansGame.pause()` останавливает аудиодвижок, `resume()` перезапускает и возвращает тот же трек с начала — иначе `AudioTrack` переживает смену состояния в мусоре.

### Процедурная графика

`ArtFactory` пекёт регионы: `sans_idle`, `sans_run`, `sans_throw`, `sans_hurt`, `eye_flame`, `flower`, `flower_angry`, `sprout`, `snapper`, `thister`, `bud`, `bone`, `bone_short`, `skull`, `skull_fire`, `seed`, `petal`, `spike`, `vine`, `heart`, `heart_empty`, `soul`, `shadow`, `ring`, `pixel`, `glow_white`, `glow_blue` и др. Палитра собрана в `Palette`; анимация — повороты/масштаб/тинт, а покадровые спрайты только у Санса и черепа.

`PixelFont` — моноширинный bitmap-шрифт 5×7, отрисованный тем же batch, с масштабом, тенью, выравниванием и прозрачностью. Никаких `BitmapFont`/TTF и атласов букв.

### Процедурный звук

`AudioEngine` — собственный синтез: отдельный поток пишет блоки по 512 **стерео-фреймов** в `AudioDevice` libGDX (44.1 кГц, 16-бит PCM, interleaved), голоса — SINE/TRI/SAW/PULSE25/SQUARE с огибающей, панорамой ±0.22, фильтрацией однополюсным LP и возвратной линией эха на 215 мс. Треки (`MusicLibrary`): `TITLE` 78 BPM, `BATTLE` 152 BPM, `LAST_BREATH` 96 BPM, `GAME_OVER` 66 BPM, `VICTORY` 128 BPM; партии заданы строками вида `"0242.242"`, где цифры — ступени лада, `_` — удержание, `x`/`o` — удар. 22 SFX-«рецепта» (`BONE_THROW` … `VINE_SWEEP`) с вариацией высоты и очередью отложенных запусков (арпеджио, сердцебиение). Пул — 32 голоса с «кражей» наиболее допетого. Если аудиосистема недоступна, игра работает тихо: движок это допускает и не падает.

---

## 5. Сохранения

`Progress` поверх `ProgressStore` (в тестах — `InMemoryProgressStore`). Ключи: `best_score`, `best_wave`, `total_runs`, `total_kills`, `best_combo`, `music`, `sfx`, `tutorial_seen`.

`submitRun(score, wave, kills, combo)` возвращает `true` только при новом рекорде по очкам; остальные показатели обновляются по принципу «не уменьшать». Флаг `tutorial_seen` используется в первый запуск: `FIGHT` из меню сначала открывает «HOW TO PLAY», оттуда же можно сразу начать бой.

Единственный сохраняемый файл игры — XML `SharedPreferences`, поэтому в `res/xml/` лежат два правила извлечения: `backup_rules.xml` (Android 11 и ниже, `<full-backup-content>` с одним `include domain="sharedpref"`) и `data_extraction_rules.xml` (Android 12+, `cloud-backup` и `device-transfer` с тем же `include`). Рекорды и переключатели звука уезжают в облако/на новый телефон, кэш и рабочие файлы libGDX — нет.

## 6. Сборка и запуск

```bash
./gradlew assembleDebug          # отладочный APK (.debug-суффикс applicationId)
./gradlew testDebugUnitTest      # 62 юнит-теста симуляции
./gradlew lint                   # статический анализ
./gradlew installDebug           # на подключённое устройство/эмулятор
./gradlew assembleRelease        # release: R8 + подпись, если задан keystore
```

Требования: JDK 17 (Gradle toolchain зафиксирует сам), Android SDK с platform 36 и build-tools. Прокси/ключи не нужны, зависимости — Maven Central и Google.

### Подпись релиза

```bash
keytool -genkeypair -v -keystore release.keystore -alias sans \
    -keyalg RSA -keysize 2048 -validity 10000
```

Данные берутся из `keystore.properties` в корне (git-ignored) или из переменных окружения:

```properties
storeFile=release.keystore
storePassword=…
keyAlias=sans
keyPassword=…
```

`SANS_KEYSTORE`, `SANS_KEYSTORE_PASSWORD`, `SANS_KEY_ALIAS`, `SANS_KEY_PASSWORD` — те же значения для CI. Если keystore не задан, release собирается не подписанным.

### Смоук-тест на эмуляторе

Каждый релизный APK проверяется на устройстве, а не только в юнит-тестах — именно так были найдены `ConcurrentModificationException` в петле снарядов и моно-`AudioDevice` при стерео-микшере. Последовательность, воспроизводимая одной командой:

```bash
$ANDROID_SDK_ROOT/emulator/emulator -avd <avd> -no-window -no-audio -no-boot-anim \
    -gpu swiftshader_indirect -read-only &            # держать в отдельной сессии
$ANDROID_SDK_ROOT/platform-tools/adb wait-for-device  # только adb из SDK: системный
                                                     # adb 36.x не договаривается с
                                                     # platform-tools 37.x
SDK=$ANDROID_SDK_ROOT/platform-tools
$SDK/adb install -r apk/sans-vs-plants-*-release.apk
$SDK/adb logcat -c
$SDK/adb shell am start -n com.vostrikov.sansvsplants/.SansGameActivity
$SDK/adb shell input tap 450 1520                    # FIGHT (координаты — под 1080×2400)
$SDK/adb shell screencap -p /sdcard/shot.png && $SDK/adb pull /sdcard/shot.png
$SDK/adb logcat -d -b crash                          # пустой буфер = падения нет
```

Проверено на API 37 / x86_64 / 1080×2400 @420dpi: старт без падений (`libgdx.so` грузится из APK), титульный экран, «HOW TO PLAY», бой с HUD и семенами, бросок кости и числа урона, `MODE` → синий режим, `SKULL` → череп с лучом, первое попадание → «LAST BREATH», второе → экран результатов, `RETRY`, BACK → меню, сохранение рекордов между запусками. Знак `V1.0.7` в меню берётся из `BuildConfig`, а `apksigner verify` подтверждает подпись отдельной строкой в выводе `build-apk.sh`. Манифест с правилами резервного копирования устанавливается на API 37 без ошибок, `dumpsys package` показывает флаги `ALLOW_BACKUP KILL_AFTER_RESTORE`; сам раунд-трип бэкапа на эмуляторе проверить нельзя — на google_apis_playstore-образе `bmgr backupnow` отвечает «Backup is not allowed», это ограничение образа, а не игры.

### Линтер

`./gradlew lintDebug` — 0 ошибок, 5 предупреждений, и все пять информационные: `OldTargetApi` (targetSdk 36, тогда как на машине установлен platform `android-37.0`) и четыре `NewerVersionAvailable`/`AndroidGradlePluginVersion` (AGP 9.5.3, Kotlin 2.5.0, JUnit 6.1). Переезд на API 37 и AGP 9.x — осознанно отложенная задача: она требует миграции DSL и проверки поведенческих изменений Android 17, а текущие версии зафиксированы в `libs.versions.toml` и полностью собираются. Преднамеренные подавления видны в манифесте: `tools:ignore="DiscouragedApi,LockedOrientationActivity,NonResizeableActivity"` у активности (портретная игра) и `tools:ignore="UnusedAttribute"` у `<application>`.

### APK и автоувеличение версии

Единственный источник версии — `version.properties` (`versionCode`, `versionName`). Скрипт `./build-apk.sh` поднимает версию перед каждой сборкой и складывает готовый файл в `apk/`:

```bash
./build-apk.sh              # bump версии → assembleRelease → подпись → apk/
./build-apk.sh --no-bump    # пересобрать ту же версию
./build-apk.sh --debug      # отладочный APK
```

## 7. Тесты

`app/src/test/kotlin/.../core/` — 62 теста, JVM, без устройства. Общая сборка в `TestSupport.kt`: фиксированный шаг 1/60 с, seed`0x5EEDBEEF`, `freeze()` для неподвижной цели, `withStableBoard()` против самозачистки волны, `Recorder` собирает события **до и после** каждого `update()` (кадр freeze-попадения сбрасывает очередь).

| Файл | Что проверяет |
|---|---|
| `LastBreathRuleTest` (7) | первое попадание не убивает и усиливает, mercy-окно, смерть со второго, остановка боя после смерти, смертельный снаряд не ломает итератор по списку снарядов |
| `BoneWeaponTest` (6) | возврат кости и два прохода урона, кулдаун и сгорание интента, синяя кость по неподвижной цели ×2.6 + стан, отсутствие бонуса по атакующей, возврат Attention, автоприцел |
| `CombatModeTest` (8) | гейт по шкале, цена входа, дренаж до нуля, выход по `MODE`, отсутствие автовключения в last breath, бластер только в синем, клампинг по полю |
| `BlasterTest` (9) | цена призыва, порядок CHARGE→FIRE→FADE, одиночный cue, урон луча 26 и один раз в цель, сбитие снарядов, лимит черепов, нехватка Attention, урон боссу, вторая фаза босса |
| `RunFlowTest` (8) | бонус за волну и перерыв, старт следующей волны, убийство засчитывается один раз, комбо, победа через босса, состав финальной волны, endless, сохранение событий в кадр freeze |
| `WaveDirectorTest` (8) | состав волн 1–3, эскалация HP, бесконечный генератор, периодичность босса, ранжир очков, валидность статов |
| `EntitiesTest` (10) | перелив урона не уходит в минус, умирающее растение не получает урона и не перезапускает анимацию смерти, `hpFraction`, критерий `isStationary`, учёт попаданий по проходам, `telegraph` снаряда, геометрия луча, флаг босса, неуязвимость мёртвого Санса |
| `ProgressTest` (6) | пустой профиль, рекорд, нерекордный забег, персистентность настроек, стирание, равенство очков — не рекорд |

## 8. Известные ограничения

- Одна локаль в UI (английский): шрифт — собственный bitmap 5×7, кириллицу он не содержит.
- Музыка — 44.1 кГц стерео, синтез в реальном времени, без сжатия: паттерны короткие, зато старт мгновенный.
- Нет сохранённого прогресса «среди забега»: смерть начинает волну заново, это осознанно для режима «одна душа».
- Вибро-отклик и геймпады не подключены.
- На эмуляторе injected-клавиши (`adb shell input keyevent`) могут вызвать soft-клавиатуру: libGDX объявляет свой `SurfaceView` текстовым редактором, чтобы работал `Gdx.input.getTextInput`. На телефоне с сенсорным управлением эффект не проявляется, а отключить его можно одной кнопкой назад.
- Переход между экранами освобождает старый явно (`SansGame.goTo`); общий атлас и шрифт живут в `SansGame` и пересоздаются только вместе с игрой.

## 9. Структура репозитория

```
app/src/main/kotlin/com/vostrikov/sansvsplants/
  SansGame.kt SansGameActivity.kt
  core/      BattleSim Entities EnemyAi WaveDirector GameConfig Progress
  render/    ArtFactory SpriteBrush PixelFont BattleRenderer ParticleField Backdrop
  audio/     AudioEngine MusicLibrary
  ui/        TouchControls Hud UiRect
  screens/   BaseScreen TitleScreen HowToScreen BattleScreen
  platform/  GdxProgressStore
app/src/main/res/            adaptive icon (mipmap-anydpi), тема, строки,
                             xml/backup_rules.xml + xml/data_extraction_rules.xml
app/src/test/kotlin/…/core/  тесты симуляции
gradle/libs.versions.toml    версии зависимостей
version.properties           версия сборки
build-apk.sh                 сборка подписанного APK с bump версии
```
