# Anonymous statistics

[По-русски ниже](#анонимная-статистика)

Release builds of Torrento Drive for Android TV send anonymous counters to the author, to show how many devices use the app
and what fails. They are on by default. **Settings → About** turns them off: from then on nothing is counted or sent.

**Counted**, with the app's version:

- devices: each reports once that it was installed, and once per day, week and month that it was used. The device keeps
  those dates itself and sends no identifier;
- launches, searches (typed or spoken; found, nothing found or failed), releases opened or failed to open;
- which tracker answered, timed out or failed, and which connection method worked;
- videos started, roughly how long they played (0–5, 5–30, 30–90, 90+ minutes), and player errors: the error's code, the
  video, audio and file format, what was done just before (seek, change of audio
  track) and whether the player went on by itself; long waits for data;
- use of voice search, settings, updates, another player, audio tracks and subtitles;
- crashes: the kind of error and the line of the app's code.

**Never sent with the statistics:** what you search for, titles, links or hashes of releases, file names, watch history, accounts, the
device's model or any identifier.

The counters are added up in one table, with no record per device or person. They go to a server the author runs on
Cloudflare. As with any request, the server sees your IP address while it answers; the app's server uses it only to limit how
often one address may send, and neither stores nor logs it. The code is in [analytics/](analytics) and in
[metrics/](app/src/main/java/io/github/nindzyago/torrentodrive/metrics).

## Wishes

The light bulb on the home screen lets you say what the app is missing. Only when you press **Send**, and whether or not the
statistics are on, the app sends the recognized text, its language and the app's version. It sends no recording and no device
identifier. As in voice search, the speech itself is recognized by your device's speech service, usually Google's.

The text is stored on the same server, where only the author reads it, also with the help of Claude, an AI assistant. The author may publish it as an
[issue](https://github.com/nindzyago/torrento-drive/issues) in this public repository, so don't say anything personal. If a
wish can't be sent, it is kept on the device and sent on a later start.

Questions: [open an issue](https://github.com/nindzyago/torrento-drive/issues).

# Анонимная статистика

Релизные сборки Torrento Drive для Android TV отправляют автору анонимные счётчики: на скольких устройствах работает
приложение и что в нём ломается. Они включены по умолчанию. Выключить их можно в **Настройки → О приложении**: после этого
ничего не считается и не отправляется.

**Считаются**, вместе с версией приложения:

- устройства: каждое один раз сообщает об установке и по одному разу за день, неделю и месяц, что им пользовались. Эти даты
  устройство хранит у себя и не отправляет никакого идентификатора;
- запуски, поиски (с клавиатуры или голосом; нашлось, не нашлось, ошибка), открытые и не открывшиеся раздачи;
- какой трекер ответил, промолчал или выдал ошибку и какой способ подключения сработал;
- запущенные видео, примерное время просмотра (0–5, 5–30, 30–90, 90+ минут) и ошибки плеера: код ошибки, формат видео, звука
  и файла что было сделано перед этим (перемотка, смена дорожки) и справился ли плеер сам; долгие ожидания данных;
- использование голосового поиска, настроек, обновления, другого плеера, аудиодорожек и субтитров;
- падения: тип ошибки и строка кода приложения.

**Никогда не отправляются со статистикой:** что ты ищешь, названия, ссылки и хеши раздач, имена файлов, история просмотра, аккаунты, модель
устройства и любые идентификаторы.

Счётчики складываются в одну таблицу, где нет записей об отдельных устройствах или людях. Они уходят на сервер автора в
Cloudflare. Как при любом запросе, сервер видит IP-адрес, пока отвечает. Он нужен только для того, чтобы ограничить частоту
запросов, и не сохраняется и не пишется в журнал.

## Пожелания

Лампочка на главном экране позволяет сказать, чего не хватает в приложении. Только после нажатия **Отправить**, и независимо от
того, включена ли статистика, приложение отправляет распознанный текст, его язык и версию приложения. Запись голоса и
идентификаторы устройства не отправляются. Саму речь, как и в голосовом поиске, распознаёт служба на устройстве, обычно от Google.

Текст хранится на том же сервере, и читает его только автор, в том числе с помощью ИИ-помощника Claude. Автор может опубликовать его как
[issue](https://github.com/nindzyago/torrento-drive/issues) в этом открытом репозитории, поэтому не говори ничего личного. Если
отправить не получилось, пожелание хранится на устройстве и уходит при одном из следующих запусков.

Вопросы: [открой issue](https://github.com/nindzyago/torrento-drive/issues).
