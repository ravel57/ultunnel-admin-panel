Запуск в docker compose:
-
```
sudo docker compose build --no-cache && sudo docker-compose up -d 
```

control.ultunnel.ru
-
Отдельный эндпоинт того же приложения: принимает от клиентского приложения
посещённые домены и даёт пользователю управлять раздельной маршрутизацией.
Авторизация — по secret key, который генерирует админка.

* описание и API — [SPLIT_ROUTING.md](SPLIT_ROUTING.md)
* конфигурация nginx — [nginx/control.ultunnel.ru.conf](nginx/control.ultunnel.ru.conf)

win / mac / apk / chrome .ultunnel.ru
-
Сборки клиентского приложения загружаются через пункт меню «Приложения» в
админке. Адреса остались прежними, в nginx изменились только пути. Приложение
узнаёт свою версию у того же адреса: `GET https://win.ultunnel.ru/version`.

* описание и API — [APP_DOWNLOADS.md](APP_DOWNLOADS.md)
* конфигурация nginx — [nginx/downloads.ultunnel.ru.conf](nginx/downloads.ultunnel.ru.conf)
