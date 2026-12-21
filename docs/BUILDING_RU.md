# Сборка BirdSocks

## Что собирается

* **`libnetbird.so`** — демон NetBird: `client/server` из NetBird за нашей точкой
  входа `appctr/birdsocksd`, из релиза, закреплённого в `appctr/NETBIRD_VERSION`
  (сверяется с `appctr/NETBIRD_SHA256`), с патчами из `appctr/patches/`.
  Статический бинарник `GOOS=linux`, по одному на ABI; приложение запускает его
  отдельным процессом.
* **`appctr.aar`** — мост gomobile (`appctr/*.go`): запускает демон и общается с
  его gRPC API.
* **`libhev-socks5-tunnel.so`** — туннель режима VPN, из подмодуля
  `app/src/main/jni/hev-socks5-tunnel`; его собирает ndkBuild в Gradle.
* **`libbyedpi.so`** — ByeDPI (`app/src/main/jni/byedpi`), его тоже собирает ndkBuild.
* **APK** — Kotlin и Compose вместе со всем перечисленным.

Демон и мост используют версию Go из `appctr/go.mod`. Встроенный адаптер HEV
возвращает код запуска в Kotlin. Не подменяйте его готовой библиотекой из
подмодуля. Для проверки HEV и ByeDPI на Linux задайте `JAVA_HOME` и выполните
`sh app/src/test/jni/check.sh` из корня проекта.

## Шаги

```bash
git clone --recursive https://github.com/bropines/birdsocks.git && cd birdsocks
# уже склонированный: git submodule update --init
export ANDROID_HOME=~/android-sdk ANDROID_NDK_HOME=~/android-sdk/ndk/28.2.13676358
cd appctr && bash build.sh && cd ..      # TS_ABIS=arm64-v8a — один ABI
./gradlew app:assembleDebug              # ставится рядом с релизом (.dev)
```

`build.sh` нужны Go (версия из `appctr/go.mod`), unzip и NDK. Если версии
gomobile и gobind отличаются от x/mobile в go.mod, скрипт собирает временные
копии инструментов. Для каждой библиотеки JNI он проверяет, что мост использует
те же исходники NetBird с патчами, что и демон. Запускайте скрипт после
любого изменения Go или патчей.

Для релизной сборки нужно хранилище ключей:

```bash
KEYSTORE_FILE="$PWD/birdsocks.jks" KEYSTORE_PASSWORD=... \
KEY_ALIAS=... KEY_PASSWORD=... ./gradlew app:assembleRelease
```

Получается по APK на каждый ABI и универсальный; `-PtargetAbi=arm64-v8a`
собирает только этот ABI. Весь порядок выпуска — [`RELEASING_RU.md`](RELEASING_RU.md).

## Подготовка F-Droid

Для локального черновика запустите `python3 -B scripts/ci/fdroid_metadata.py --draft`.
Вместо хеша там будет `RELEASE_COMMIT_REQUIRED`. После публикации тега
и четырёх подписанных APK из чистой копии тега запустите скрипт без
`--draft`. Сохраните результат как `metadata/io.github.bropines.birdsocks.yml`
в отдельной копии fdroiddata и проверьте его средствами F-Droid.

Для сравнения с релизом нужны одинаковая версия Go, каталог сборки
`/home/vagrant/build/io.github.bropines.birdsocks` и тот же NDK.
При `-PtargetAbi` берите именно APK указанной архитектуры. Дополнительный
универсальный файл сохраняет порядок записей манифеста. Отключение
обновлений для магазина выполняется в приложении через `UpdateChannel`.
Флаг `-PselfUpdate=false` меняет APK и для сравнения с релизом не подходит.
Сверяйте каждую пару командой `apksigcopier compare --unsigned signed.apk unsigned.apk`.

## Изменения в демоне

Правьте `appctr/netbird_src/`, затем пересоздайте патчи:

```bash
bash appctr/patches/recreate_patches.sh
```

Скрипт сравнивает с нетронутым `appctr/netbird_orig/` и перечисляет файлы каждого
патча; для нового добавьте строку `make_patch`. Патчи должны накладываться с
`patch -p1 -F0`.

`build.sh --prepare` также сверяет go-rosenpass v0.5.42 с исходным `go.sum`
NetBird и применяет `appctr/rosenpass/*.patch` в отдельной копии. Изменения
транспорта и жизненного цикла библиотеки сохраняйте в этих патчах. Скрипт
пересоздания обрабатывает только NetBird, включая патчи 13 (netstack) и
14 (статусы). После сохранения правок обе копии можно пересоздать командой
`bash appctr/build.sh --prepare --clean`.

Дополнительная блокировка строгого Rosenpass реализована в патче 15 для NetBird и `appctr/wireguard/guard.patch`. Второй патч применяется к отдельной копии версии wireguard-go из NetBird. После подготовки запустите `go test -race -run TestRosenpassGuard ./device` в `appctr/wireguard_src`. Если сервер требует ML-KEM, подключение прервётся.

## Проверка демона без телефона

Тестам Go нужно только пропатченное дерево, без NDK; CI гоняет пакеты,
перечисленные в `.github/workflows/ci.yml`:

```bash
bash appctr/build.sh --prepare
cd appctr/netbird_src && go test -ldflags=-checklinkname=0 \
    ./client/iface/netstack/... ./client/net/ ./client/birdsocksd/ ./client/internal/rosenpass
```

Сборка для хоста выполняет тот же код (это Linux-бинарник):

```bash
cd appctr/netbird_src && CGO_ENABLED=0 go build -ldflags=-checklinkname=0 \
    -o /tmp/nb/libnetbird.so ./client/birdsocksd && cd ..
BIRDSOCKS_LIVE_LIB=/tmp/nb go test -run TestDaemonLive -v .
```

С `BIRDSOCKS_LIVE_SETUP_KEY=<ключ>` тест ещё и регистрирует узел и подключается.

## Регрессионные проверки

В CI под Linux нагрузочный тест SOCKS5 идёт 20 секунд. На каждом круге он
оставляет 128 TCP-соединений полузакрытыми, проверяет передачу данных в обе
стороны и возвращение числа дескрипторов и горутин к исходным значениям с
небольшим допуском. Для повтора еженедельного десятиминутного запуска после
подготовки дерева с патчами выполните

```bash
cd appctr/netbird_src
BIRDSOCKS_SOAK_SECONDS=600 go test -ldflags=-checklinkname=0 -count=1 \
    -run '^TestSOCKS5Soak$' -timeout=13m -v ./client/iface/netstack/
```

Задача Android собирает отладочный APK для x86_64 и APK с тестами. На временных
эмуляторах API 24, 29 и 37 проверяется передача данных через локальный SOCKS5
при отключении и восстановлении мобильной сети. На API 29 и 37 также проверяется
переход между Wi-Fi и мобильной сетью. Тесты локального прокси обходятся
без входа в NetBird.

После сборки ядра для arm64 запустите `bash scripts/ci/compare_ui.sh` для
сравнения одиннадцати снимков экранов подключения, диагностики, VPN, логов
и планшетного интерфейса на русском и английском языках. При намеренном изменении интерфейса проверьте результаты
`./gradlew app:updateDebugScreenshotTest` в
`app/src/screenshotTestDebug/reference/` и скопируйте только соответствующие
PNG в `scripts/ci/golden/`.

По понедельникам и при ручном запуске `reliability.yml` также проверяет
применимость патчей к последнему стабильному NetBird во временном каталоге и
сверяет общий код Kotlin с TailSocks. Для локальной проверки запустите
`bash scripts/ci/netbird_update.sh` с авторизованным GitHub CLI и
`python3 scripts/tailsocks_ui_diff.py --check` с репозиторием TailSocks в
соседнем каталоге. Обе проверки оставляют исходники без изменений.
В сводке релизной сборки видны изменения размера APK по ABI и отличия
встроенного списка зависимостей от списка в предыдущем стабильном теге.
