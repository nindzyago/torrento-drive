# Anonymous statistics

[По-русски ниже](#анонимная-статистика)

Release builds of Torrento Drive for Android TV can send anonymous counters to the author, to show how many devices use the
app and what fails. **Nothing is sent until you answer the notice** the app shows on its first start. **Don't send** turns the
counters off, and **Settings → About** changes the choice at any time.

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

**Never sent:** what you search for, titles, links or hashes of releases, file names, watch history, accounts, the
device's model or any identifier.

The counters are added up in one table, with no record per device or person. They go to a server the author runs on
Cloudflare. As with any request, the server sees your IP address while it answers; the app's server uses it only to limit how
often one address may send, and neither stores nor logs it. The code is in [analytics/](analytics) and in
[metrics/](app/src/main/java/io/github/nindzyago/torrentodrive/metrics).

Questions: [open an issue](https://github.com/nindzyago/torrento-drive/issues).

# Анонимная статистика

Релизные сборки Torrento Drive для Android TV могут отправлять автору анонимные счётчики: на скольких устройствах работает
приложение и что в нём ломается. **Ничего не отправляется, пока ты не ответишь на уведомление** при первом запуске. Кнопка
**Не отправлять** выключает счётчики, а в **Настройки → О приложении** выбор можно изменить в любой момент.

**Считаются**, вместе с версией приложения:

- устройства: каждое один раз сообщает об установке и по одному разу за день, неделю и месяц, что им пользовались. Эти даты
  устройство хранит у себя и не отправляет никакого идентификатора;
- запуски, поиски (с клавиатуры или голосом; нашлось, не нашлось, ошибка), открытые и не открывшиеся раздачи;
- какой трекер ответил, промолчал или выдал ошибку и какой способ подключения сработал;
- запущенные видео, примерное время просмотра (0–5, 5–30, 30–90, 90+ минут) и ошибки плеера: код ошибки, формат видео, звука
  и файла что было сделано перед этим (перемотка, смена дорожки) и справился ли плеер сам; долгие ожидания данных;
- использование голосового поиска, настроек, обновления, другого плеера, аудиодорожек и субтитров;
- падения: тип ошибки и строка кода приложения.

**Никогда не отправляются:** что ты ищешь, названия, ссылки и хеши раздач, имена файлов, история просмотра, аккаунты, модель
устройства и любые идентификаторы.

Счётчики складываются в одну таблицу, где нет записей об отдельных устройствах или людях. Они уходят на сервер автора в
Cloudflare. Как при любом запросе, сервер видит IP-адрес, пока отвечает. Он нужен только для того, чтобы ограничить частоту
запросов, и не сохраняется и не пишется в журнал.

Вопросы: [открой issue](https://github.com/nindzyago/torrento-drive/issues).
