# Omalauncher+ (форк Shorux)

Это форк [SimonSchubert/omalauncher](https://github.com/SimonSchubert/omalauncher) со своими доработками.

- `main` — точная копия оригинала, обновляется автоматически. Руками не трогать.
- `custom` (ветка по умолчанию) — оригинал плюс наши изменения; из неё собираются релизы.
- Приложение: `dev.omalauncher.my` («Omalauncher+»), стоит рядом с официальным. Обновляется сам из своих настроек (раньше через Obtainium).

## Что можно сессиям Claude без отдельного вопроса

Владелец разрешил это заранее (2 декабря 2026) и только для репозитория `Shorux/omalauncher`:

- коммитить и пушить прямо в `custom`, без веток и PR;
- запускать сборки и следить за ними, чинить упавшие;
- вливать изменения автора и решать конфликты;
- менять `.github/workflows/fork.yml`, если этого требует сборка.

Нельзя без прямой просьбы: force-push и переписывание истории, удаление релизов и веток, PR, issue и комментарии в
репозитории автора, изменение секретов и ключа подписи. Ключи, токены и личные данные никогда не попадают в коммиты,
логи и релизы: репозиторий публичный.

## Порядок работы

Над форком работает несколько сессий, поэтому сначала всегда `git pull --no-rebase`.

1. Клон на телефоне: `~/src/omalauncher`, ветка `custom`. `origin` — форк, `upstream` — автор.
2. Правка. Наши места в коде помечать комментарием `// Fork: …`; новое по возможности класть в отдельный файл, чтобы
   меньше конфликтовать с автором.
3. Коммит и `git push`. Пуш в `custom` сам запускает сборку. На телефоне Android SDK нет, Kotlin проверяет только CI.
4. Дождаться результата своего коммита и только потом говорить, что готово:
   ```sh
   gh run list -R Shorux/omalauncher -c "$(git rev-parse HEAD)"
   gh run view <id> -R Shorux/omalauncher --log-failed | grep ' e: '
   gh release list -R Shorux/omalauncher -L 1
   ```
   Сборка идёт 10–15 минут, дольше, если заново собираются нативные библиотеки. Новый пуш отменяет сборку, ждущую в
   очереди, но не ту, что уже идёт: правки из отменённой попадут в следующую. Если сборка не появилась, запустить её:
   `gh workflow run fork.yml -R Shorux/omalauncher --ref custom -f build=true`.
   Ответ «Actions has been disabled for this repository» значит, что GitHub сам отключил сборки в форке: владелец жмёт
   зелёную кнопку на странице Actions репозитория, через API это не включить. Правки отправлять пачками, не по одной;
   если менялась только документация, добавить в сообщение коммита `[skip ci]`.
5. Релиз называется `v<версия автора>.<номер сборки>`. О новой сборке лаунчер сообщает сам (уведомление с кнопкой
   «обновить», в течение 15 минут), отдельный `omalauncher notify` не нужен. Установленная
   версия: `omalauncher version`. Анимации и жесты отсюда не проверить, об этом говорить прямо.

Чат с Claude перед сборкой можно увидеть: ветка `preview` (рабочая копия `~/src/omalauncher-chat`) только рисует его экраны
(`app/src/shots`, `.github/workflows/shots.yml`), `chat-shots` ждёт и кладёт картинки в `~/.cache/chat-shots`. Потом
`git merge origin/preview` в `custom`.

Виджеты (`~/.config/omalauncher/widgets`) сборки не требуют. Но если виджету нужна новая возможность лаунчера, сначала
владелец обновляется, потом меняется виджет, иначе на старой версии он сломается.

## Конфликты с автором

`fork.yml` каждый день вливает `upstream/main`. При конфликте падает шаг «Merge upstream», и новых сборок нет, пока
конфликт не решён (пуши в `custom` тоже падают на этом шаге).

```sh
cd ~/src/omalauncher && git pull --no-rebase
git fetch upstream main && git merge upstream/main
git diff            # решить, сохранив и правку автора, и нашу; затем git add, git commit, git push
```

- Клон частичный. Если merge пишет `could not fetch … from promisor remote`:
  `git config remote.upstream.promisor true && git config remote.upstream.partialclonefilter blob:none`.
- Чаще всего конфликтуют списки в `owl/…/lang/Builtins.kt` и `Schema.kt` (обе стороны дописывают одну строку: оставить
  оба слова), а также `HomeGrid.kt`, `Home.kt`, `Launcher.kt`, `LauncherState.kt`, `Folders.kt`, `AndroidApps.kt`, `Media.kt`.
- Проверить, не изменил ли автор сборку: `git diff ORIG_HEAD HEAD -- .github/workflows/release.yml scripts`. Новые шаги
  из его `release.yml` нужно перенести в `fork.yml`.

## Наши изменения

- Запуск приложений с анимацией из иконки (`apps/LaunchOrigin.kt`), круглые иконки, шрифт `font = "sans"`.
- Док отдельным слоем, размытие под меню, строка поиска едет вверх вместе с меню, шестерёнка в ней.
- Папки раскрываются из иконки; перетаскивание уступает место, виджет раздвигает соседей (`HomeGrid.kt`).
- Виджеты других приложений: `widgets/AppWidgets.kt`, `ui/home/AndroidWidgets.kt`. В `layout.toml` они не пишутся.
- owl: `android.wellbeing` и `wellbeing("usage"|"steps")` (`runtime/Wellbeing.kt`); `media("play", "пакет")`.
- Светлая пара темы: если рядом с темой `X` есть `X-light`, в светлом режиме телефона показывается она
  (`theme/LightPair.kt`). Пара к ristretto лежит на телефоне: `~/.config/omarchy/themes/ristretto-light`.
- Значок удалённого приложения сам уходит с главного экрана и из папок (`HomeItems.removePackage`).
- Прозрачный виджет (`background: transparent`) рисуется без подложки и рамки.
- Страница-виджет (face), в поле которой печатают, не обводится рамкой фокуса и не теряет углы (`Home.kt`).
- Фон и сон (`linux/KeepAlive.kt`): исполняемые файлы из `~/.config/omalauncher/background` всегда запущены, убитые
  Android поднимаются снова, при включении экрана сразу. Процессор не спит, только пока работает Claude: его хуки
  (`/etc/claude-code/managed-settings.d/omalauncher.json`, `omalauncher-awake`) ведут файлы в `/run/user/0/awake`;
  ниже 15 % без зарядки телефон спит как обычно.
- Закреплённые чаты общие с виджетом «чаты Claude»: `~/.local/state/claude-chats/pins`, по номеру в строке.
- Чат с Claude (`chat/`, `ui/chat/`, `ChatActivity.kt`, «Поделиться» через `.ShareToChat`, слова в `fork_chat_strings.xml`): обёртка над `claude -p` со stream-json,
  внешне по идеям мобильного чата Orca. Claude работает только по делу: запускается с сообщением, через 5 минут простоя
  завершается, чат продолжается по `--resume`. Сообщение, отправленное заново: `--resume-session-at`, файлы назад:
  свои снимки (`ChatUndo`: перед сообщением и после ответа смотрит домашнюю папку, `/etc`, `/usr/local/bin`, `Download` и
  `Documents`, содержимое держит в закрытой папке лаунчера 14 дней), а для старых сообщений `rewind_files`; отменённые ветки
  в записи чата пропускает `ChatThread.rewritten`. Плашка и лист «Изменения» берут файлы тоже из `ChatUndo` (`did`, разница — `LineDiff`), вместе с тем,
  что сделали команды; где снимков нет — из правок самого Claude (`changes`). Чат, найденный поиском по списку, открывается на найденном месте (`ui/chat/Find.kt`);
  поиска в самом чате нет: владелец его убрал 03.12.2026. Лимиты и контекст — своей кнопкой в шапке (`Limits.kt`). Что в чате шло долго,
  пишется в Linux: `~/.local/state/claude-chats/times` (`ChatTimes`), другого способа увидеть это на телефоне нет. Расписание (`ChatPlan`, `ChatSchedule`): файлы
  `~/.config/omalauncher/schedule/*.json`, ошибки в них в `errors.txt` рядом; будит `AlarmManager`, при заряде ниже 15% ждёт
  зарядки; ответ, начатый с `[quiet]`, приходит без уведомления. Из Linux: `omalauncher-chat [номер сессии|new]`.
- Telegram владельца в чате (MCP `tg-user`, ставится отдельно, здесь только вид): действие, которое что-то меняет, показано словами
  и целиком («Кому / Текст / Файлы»), без «Всегда разрешать»; длинное не подтвердить из уведомления (`chat/TelegramAsk.kt`, `ui/chat/TelegramAsk.kt`).
- Лаунчер обновляет себя сам, без Obtainium: настройки → «обновления системы» → «лаунчер» (`src/foss`: `LauncherUpdates.kt`,
  `ApkInstall.kt`, `LauncherUpdateRow.kt`). Берёт APK из релизов этого форка, сверяет SHA-256 и ставит через
  PackageInstaller. О новой сборке говорит уведомление (`UpdateNotice.kt`). Обновление обрывает весь Linux, поэтому ждёт, пока Claude закончит (файлы `/run/user/0/awake`).

## Секреты репозитория

`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS` (ключ подписи; без него обновления не встанут поверх установленной
версии), `FORK_TOKEN` (токен с правом workflow для синхронизации). Копия ключа на телефоне: `~/.config/omalauncher-fork`.
