# [win/mac/apk/chrome].ultunnel.ru — раздача приложений и проверка обновлений

Сборки клиентского приложения лежат в самой админке. Адреса, по которым их
скачивают, остались прежними — меняются только пути в nginx, которые теперь
смотрят в `ultunnel-admin-panel`.

| Платформа     | Адрес                 | Куда проксировать          |
|---------------|-----------------------|----------------------------|
| Windows       | `win.ultunnel.ru`     | `/apps/download/windows`   |
| macOS (ARM)   | `mac.ultunnel.ru`     | `/apps/download/macos`     |
| macOS (Intel) | `mac-x64.ultunnel.ru` | `/apps/download/macos-x64` |
| Android       | `apk.ultunnel.ru`     | `/apps/download/android`   |
| Chrome        | `chrome.ultunnel.ru`  | `/apps/download/chrome`    |

Платформу в пути можно писать любым привычным именем: `win`, `windows`, `exe`;
`mac`, `macos`, `dmg`, `arm64`; `mac_x64`, `mac-x64`, `macx64`, `mac-intel`;
`apk`, `android`; `chrome`, `crx`. Так старый конфиг nginx переносится без
переименований.

### Две сборки macOS

ARM и Intel — **разные платформы**, а не два файла одной. Так проверка
обновления отвечает той сборкой, которая нужна спросившему: один клиент на
Intel не получит в ответ версию для Apple Silicon. Версии у них независимы,
одинаковый номер на обеих допустим.

Голые имена (`mac`, `macos`, `osx`, `dmg`) остались за ARM-сборкой, поэтому
всё, что уже указывает на `mac.ultunnel.ru`, продолжает работать как работало.
Намеренно **не** распознаётся голое `x64`: Windows тоже x64.

Новый хост `mac-x64.ultunnel.ru` требует A-записи и включения в сертификат.
Если заводить поддомен не хочется, Intel-сборка доступна и по пути
`/apps/download/macos-x64` в самой админке — достаточно добавить `location`
на любом существующем хосте.

---

## Как это собрано

| Слой             | Где                                                                  | Что делает                                                                        |
|------------------|----------------------------------------------------------------------|-----------------------------------------------------------------------------------|
| Админка          | `ultunnel-front`, `src/components/main-window/AppReleasesDialog.vue` | Пункт меню **Приложения**: загрузка сборки, история, «сделать текущей», удаление. |
| Админский API    | `controller/app/AppReleaseAdminController.kt`                        | `/api/v1/apps/**` — за сессией админа.                                            |
| Публичный API    | `controller/app/AppDownloadController.kt`                            | `/apps/**` — без авторизации: скачивание и проверка версии.                       |
| Логика           | `service/app/AppReleaseService.kt`                                   | Файл на диск, метаданные в БД, выбор текущей сборки, чистка старых.               |
| Сравнение версий | `service/app/AppVersions.kt`                                         | `1.10` новее `1.9`, `1.4.0` новее `1.4.0-rc1`.                                    |
| Данные           | `model/app/AppRelease.kt`                                            | Таблица `app_release`, создаётся автоматически (`ddl-auto: update`).              |

Файлы сборок **не** лежат в базе: установщик — это сотни мегабайт. На диске
каталог из `app.releases.storage-dir`, в docker compose он вынесен на том
`app-releases`. Без тома пересборка контейнера оставит адреса пустыми.

Колонка `platform` хранится через `AppPlatformConverter`, а не как
`@Enumerated`. Это не стилистика: на enum-колонку Hibernate вешает
check-constraint со списком значений, известных на момент создания таблицы, и
`ddl-auto: update` его никогда не расширяет. Добавление платформы тогда роняет
её загрузку прямо в базе — приложение при этом считает, что всё в порядке.
Старым базам constraint снимает `AppReleaseSchemaFixup` при старте; вручную это
`alter table app_release drop constraint app_release_platform_check;`.

---

## Проверка обновления из приложения

Приложение спрашивает свой же адрес:

```
GET https://win.ultunnel.ru/version
```

и получает **только версию текстом**, без JSON:

```
1.4.2
```

Этого достаточно, чтобы сравнить со своей версией и решить, пора ли скачивать
`https://win.ultunnel.ru/`. Парсер не нужен — удобно для установщика или
скрипта.

Если нужен ответ целиком — либо `Accept: application/json`, либо `?format=json`.
А если передать свою версию, сервер сам скажет, нужно ли обновляться:

```
GET https://win.ultunnel.ru/version?version=1.4.1&format=json
```

```json
{
  "platform": "windows",
  "version": "1.4.2",
  "versionCode": null,
  "fileName": "UlTunnel-1.4.2-setup.exe",
  "sizeBytes": 3200000,
  "sha256": "d878…b0c1",
  "releaseNotes": "Починили реконнект",
  "mandatory": true,
  "publishedAt": "2026-11-18T18:27:02.720732Z",
  "downloadUrl": "https://win.ultunnel.ru",
  "currentVersion": "1.4.1",
  "updateAvailable": true
}
```

* `updateAvailable` — главный флаг: сравнение уже сделано на сервере.
* `mandatory` — становится `true` только вместе с `updateAvailable`: на свежей
  версии приложение не будет требовать обновиться само на себя.
* `sha256` — чем проверить скачанный файл.
* `versionCode` — если передать `versionCode=`, сравнение идёт по нему, а не по
  строке версии. Для Android это надёжнее.

Те же данные отдают заголовки ответа, если тело разбирать не хочется:
`X-App-Version`, `X-App-Version-Code`, `X-App-Update-Available`.

### Минимальный клиент

```bash
latest=$(curl -fsS https://win.ultunnel.ru/version)
[ "$latest" != "$MY_VERSION" ] && curl -fL -o setup.exe https://win.ultunnel.ru/
```

```kotlin
// Android: сравнение по versionCode
val url = "https://apk.ultunnel.ru/version?versionCode=$BUILD_NUMBER&format=json"
val answer = json.decodeFromString<UpdateCheck>(URL(url).readText())
if (answer.updateAvailable) showUpdateDialog(answer)
```

```javascript
// Chrome-расширение
const r = await fetch(`https://chrome.ultunnel.ru/version?version=${chrome.runtime.getManifest().version}`,
    {headers: {Accept: "application/json"}})
const {updateAvailable, downloadUrl} = await r.json()
```

Ответ отдаётся с `Cache-Control: no-store` — иначе клиенты сидели бы на старой
версии ещё сутки после релиза.

---

## Публичные ручки

| Метод | Путь                                  | Зачем                                                                                          |
|-------|---------------------------------------|------------------------------------------------------------------------------------------------|
| `GET` | `/apps/download/{platform}`           | Текущая сборка. Поддерживает `Range`: оборванная закачка продолжается, а не начинается заново. |
| `GET` | `/apps/download/{platform}/{version}` | Конкретная сборка — закрепить или откатить вручную.                                            |
| `GET` | `/apps/version/{platform}`            | Версия текстом; с `?format=json` или `Accept: application/json` — ответ целиком.               |
| `GET` | `/apps/api/v1/update/{platform}`      | То же самое, всегда JSON.                                                                      |
| `GET` | `/apps/api/v1/latest`                 | Текущие сборки всех платформ разом — для страницы загрузок.                                    |

Параметры проверки: `version` (своя версия) и `versionCode` (свой номер сборки);
оба необязательны.

Ответ при ошибке — JSON с полем `message`: `400` на неизвестную платформу, `404`
если сборки ещё нет.

---

## Админские ручки

Всё за сессией админа, как и остальной `/api/v1`.

| Метод    | Путь                        | Зачем                                                                                                                            |
|----------|-----------------------------|----------------------------------------------------------------------------------------------------------------------------------|
| `GET`    | `/api/v1/apps`              | Платформы, текущие сборки и история.                                                                                             |
| `POST`   | `/api/v1/apps/upload`       | `multipart/form-data`: `platform`, `version`, `file`, плюс необязательные `versionCode`, `releaseNotes`, `mandatory`, `publish`. |
| `POST`   | `/api/v1/apps/{id}/publish` | Сделать сборку текущей. Этим же откатываются назад.                                                                              |
| `POST`   | `/api/v1/apps/{id}`         | Поправить `releaseNotes` / `mandatory` без перезаливки.                                                                          |
| `DELETE` | `/api/v1/apps/{id}`         | Удалить сборку вместе с файлом.                                                                                                  |

`publish=false` заливает сборку тихо: адрес продолжает отдавать прежнюю, пока её
не сменят кнопкой. Удаление текущей сборки передаёт звание предыдущей — платформа
не остаётся без файла, пока есть хоть один.

---

## Настройки

```yaml
app:
  releases:
    storage-dir: ${APP_RELEASES_DIR:data/app-releases}
    keep-per-platform: 10
    download-urls:
      windows: https://win.ultunnel.ru
      macos: https://mac.ultunnel.ru
      macos-x64: https://mac-x64.ultunnel.ru
      android: https://apk.ultunnel.ru
      chrome: https://chrome.ultunnel.ru
```

* `storage-dir` — каталог со сборками. В compose смонтирован том `app-releases`.
* `keep-per-platform` — сколько сборок держать на платформу; лишние удаляются при
  загрузке новой. Текущая не удаляется никогда. `0` — хранить всё.
* `download-urls` — адреса, которые подставляются в ответ проверки обновления.

Предел размера загрузки — `spring.servlet.multipart.max-file-size` (1 ГБ).
Такой же `client_max_body_size` нужен **на хосте админки**, а не на хостах
раздачи: сборка заливается через `POST /api/v1/apps/upload`, то есть на тот же
адрес, где открыта админка. По умолчанию в nginx стоит `client_max_body_size 1m`,
и без правки загрузка установщика оборвётся с 413 ещё до приложения.

---

## nginx

Готовый конфиг — [`nginx/downloads.ultunnel.ru.conf`](nginx/downloads.ultunnel.ru.conf):
один `server` на все четыре хоста, платформа выбирается по имени хоста.

nginx работает в контейнере `nginx_config_builder`, куда `/var/nginx_config_builder`
смонтирован как `/etc/nginx`. Подключается только `conf.d` — в `nginx.conf` есть
`include /etc/nginx/conf.d/*.conf;`, а `sites-available` не читается вовсе:

```bash
sudo cp nginx/downloads.ultunnel.ru.conf /var/nginx_config_builder/conf.d/
sudo docker exec nginx_config_builder nginx -t
sudo docker exec nginx_config_builder nginx -s reload
```

Проксируется в `upstream admin.ultunnel` — то же приложение, что обслуживает
админку. Своего `upstream` с `127.0.0.1` в конфиге нет намеренно: сеть контейнера
`bridge`, и этот адрес указывал бы на сам контейнер, а не на хост.
