#!/bin/bash
# Набор вида Omalauncher+: темы, стиль, меню приложений, док и виджеты. Запускать в терминале лаунчера:
#   curl -fsSL https://raw.githubusercontent.com/Shorux/omalauncher/custom/look/install.sh | bash
# Вернуть, как было:
#   curl -fsSL https://raw.githubusercontent.com/Shorux/omalauncher/custom/look/install.sh | bash -s undo
set -euo pipefail
from=${LOOK_FROM:-https://raw.githubusercontent.com/Shorux/omalauncher/custom/look}
backup=$HOME/.local/share/omalauncher-look
layout=$HOME/.config/omalauncher/home/layout.toml
pause=${LOOK_PAUSE:-4}

# Где лежит файл набора на телефоне.
place() { case $1 in bin/*) echo "$HOME/.local/$1" ;; *) echo "$HOME/.config/$1" ;; esac; }

main() {
  if [ "${1:-}" = undo ]; then
    [ -f "$backup/files.txt" ] || { echo "Набор не ставили: возвращать нечего."; exit 1; }
    while read -r f; do
      to=$(place "$f")
      if [ -e "$backup/old/$f" ]; then cp "$backup/old/$f" "$to"; else rm -f "$to"; fi
    done < "$backup/files.txt"
    sleep "$pause"
    [ -f "$backup/layout.toml" ] && cp "$backup/layout.toml" "$layout"
    rm -rf "$backup"
    echo "Вернул прежний вид."
    exit 0
  fi

  # У оригинального лаунчера номер короче, и половина набора в нём не работает.
  version=$(omalauncher version 2>/dev/null | sed -n 's/.*"version":"\([^"]*\)".*/\1/p') || true
  case $version in
    *.*.*.*) ;;
    *) echo "Нужен Omalauncher+: https://github.com/Shorux/omalauncher/releases/latest"; exit 1 ;;
  esac

  echo "1/3 Скачиваю"
  new=$(mktemp -d); trap 'rm -rf "$new"' EXIT
  curl -fsSL "$from/files.txt" -o "$new/files.txt"
  while read -r f; do
    mkdir -p "$new/$(dirname "$f")"
    curl -fsSL "$from/files/$f" -o "$new/$f"
  done < "$new/files.txt"

  echo "2/3 Ставлю, прежнее сохраняю"
  # Второй раз — обновление: прежним остаётся то, что было до набора.
  mkdir -p "$backup/old"
  touch "$backup/files.txt"
  if [ ! -e "$backup/layout.toml" ] && [ -f "$layout" ]; then cp "$layout" "$backup/layout.toml"; fi
  while read -r f; do
    to=$(place "$f"); mkdir -p "$(dirname "$to")"
    if ! grep -qxF "$f" "$backup/files.txt"; then
      if [ -e "$to" ]; then mkdir -p "$backup/old/$(dirname "$f")"; cp "$to" "$backup/old/$f"; fi
      echo "$f" >> "$backup/files.txt"
    fi
    cp "$new/$f" "$to.new" && mv "$to.new" "$to"
  done < "$new/files.txt"
  chmod +x "$HOME/.local/bin/claude-chats"

  echo "3/3 Раскладываю главный экран"
  if [ -e "$backup/placed" ] || [ ! -f "$layout" ]; then
    echo "    уже разложен, не трогаю"
  else
    # Лаунчер замечает новые виджеты и сам ставит их, куда придётся: после этого их место здесь.
    sleep "$pause"
    awk '
      function ours() {
        print "[[page]]\ntiles = ["
        print "  { widget = \"07-comic-header.owl\", x = 0, y = 0, w = 4, h = 3 },"
        print "  { widget = \"09-wellbeing.owl\", x = 0, y = 3, w = 4, h = 1 },"
        print "  { widget = \"08-ring-folder.owl\", x = 1, y = 5, w = 2, h = 3 },\n]\n"
        print "[[page]]\ntiles = [\n  { widget = \"40-claude-history.owl\", x = 0, y = 0, w = 4, h = 7 },\n]\n"
        put = 1
      }
      # Места выше — для сетки в четыре столбца, как в стиле набора.
      /^columns/ && !put && !cols { $0 = "columns = 4"; cols = 1 }
      /07-comic-header\.owl|08-ring-folder\.owl|09-wellbeing\.owl|40-claude-history\.owl/ && !/tiles/ { next }
      /^\[\[page\]\]/ && !put { held = $0; next }
      held != "" { if (/^tiles/) ours(); print held; held = "" }
      /^\[/ && !/^\[\[page\]\]/ && !put { ours() }
      { print }
      END { if (held != "") print held; if (!put) ours() }
    ' "$layout" > "$layout.new"
    mv "$layout.new" "$layout"
    touch "$backup/placed"
  fi
  echo "Готово. Вернуть, как было: та же команда с «| bash -s undo» на конце."
}

main "$@"
