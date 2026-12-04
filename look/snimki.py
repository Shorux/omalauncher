#!/usr/bin/env python3
"""Снимки вида для первых экранов лаунчера (ui/setup/): его же виджеты с выдуманными данными, днём и ночью.

Запускать на телефоне с Omalauncher+: рисует сам лаунчер (owl-check), на пару секунд появляется приложение zz-snimok.
Снимки: app/src/main/res/drawable-nodpi/first_{ours,ours_light,omarchy}.webp. Поменялись виджеты набора — запустить снова.
"""
import re, subprocess, sys
from pathlib import Path
from PIL import Image, ImageDraw

HERE = Path(__file__).resolve().parent
OUT = HERE.parent / "app/src/main/res/drawable-nodpi"
WIDGETS = Path.home() / ".config/omalauncher/widgets"
# Весь экран, как у телефона на снимке автора.
W, H = 384, 852
# Суббота, 12 сентября 2026: 14:05 и 22:40 по Ташкенту.
DAY, NIGHT = 1789203900, 1789234800
# Первые из закреплённых в strip.owl набора.
APPS = ["com.google.android.dialer", "com.google.android.apps.messaging", "org.telegram.messenger", "com.android.chrome"]


def colors(theme):
    text = (HERE / f"files/omarchy/themes/{theme}/colors.toml").read_text()
    names = {"background": "background", "foreground": "foreground", "accent": "accent", "muted": "dark_foreground"}
    return {k: re.search(rf'^{name} = "(.*)"', text, re.M)[1] for k, name in names.items()}


def parts(name, drop):
    """Что до вида виджета и сам вид; источники и то, что названо в drop, заменяет придуманное."""
    text = (HERE / f"files/omalauncher/widgets/{name}").read_text()
    body = text[text.index("{") + 1 : text.rindex("}")]
    body = re.sub(r"\n  screen \{.*\n  \}\n", "\n", body, flags=re.S)
    at = re.search(r"^  (Box|Row|Column) \{", body, re.M).start()
    head, view = body[:at], body[at:]
    head = re.sub(r"^  (size|minSize|padding|background|fps|meta)\b.*\n", "", head, flags=re.M)
    head = re.sub(r"^  source .*\n", "", head, flags=re.M)
    for word in drop:
        head = re.sub(rf"^  (let|state) {word} =.*\n", "", head, flags=re.M)
    return head, view


def still(text):
    """Без нажатий: они требуют источников, которых здесь нет."""
    while (at := re.search(r"\bonTap: ", text)):
        i, depth = at.end(), 0
        # До конца строки, если скобки закрыты; у действий в блоке — до последней из них.
        while i < len(text) and not (depth == 0 and text[i] in "\n;}"):
            depth += {"{": 1, "(": 1, "}": -1, ")": -1}.get(text[i], 0)
            i += 1
        text = text[: at.start()] + text[i + (text[i] == ";") :]
    return text


def tiled(text, w, h):
    return text.replace("tileWidth ??", f"{w} ??").replace("tileHeight ??", f"{h} ??")


def app(light):
    c = colors("ristretto-light" if light else "ristretto")
    paper = "#dfc8b6" if light else "#4a3e3a"
    now = DAY if light else NIGHT
    ground = "alpha(background, 0.55)"
    head, view = parts("07-comic-header.owl", ["lat", "lon", "hour"])
    head = tiled(head, 356, 213)
    well, wellview = parts("09-wellbeing.owl", [])
    well = tiled(well, 356, 63)
    ring, ringview = parts("08-ring-folder.owl", ["q", "maxApps", "all", "found", "shown"])
    ring = re.sub(r"\bicon\b", "ringIcon", ring).replace(" persist", "\n  let shown = ring")
    ringview = re.sub(r"\bicon\b(?!:)", "ringIcon", ringview)
    code = 2 if light else 1
    made = f"""
  let now = {now}
  let tick = {now}
  let hour = {14 if light else 22}
  let m = {{title: "Лунная соната", artist: "Бетховен", duration: 300, position: 190, playing: true, art: null}}
  let cal = {{granted: true, events: []}}
  let alarm = {{set: true, app: "droom.sleepIfUCan", time: {now - now % 86400 + 86400 + 2 * 3600 + 1800}}}
  let wx = {{current: {{time: {now}, temperature_2m: {26 if light else 18}, weather_code: {code}, is_day: {int(light)}, precipitation_probability: 0}}, hourly: {{time: [{now + 3600}], weather_code: [{code}], precipitation_probability: [0]}}, daily: {{time: [{now - 40000}, {now + 40000}], temperature_2m_max: [28, 27], temperature_2m_min: [15, 14], sunset: [{now - 20000}, {now + 60000}]}}}}
  let w = {{usage: true, screenTime: 7500, stepsGranted: true, steps: 6240}}
"""
    dock = " ".join(f'Box {{ weight: 1; align: center; Image {{ src: "app:{a}"; size: 60 }} }}' for a in APPS)
    # Строка ввода и строка состояния — не виджеты: их рисует сам лаунчер (ui/home/PromptBar.kt) и телефон.
    bars = "; ".join(f"line({x}, {12 - h}, {x}, {12 + h}, stroke: foreground, width: 2.4, cap: round)" for x, h in ((4.5, 2), (8.25, 5), (12, 8.5), (15.75, 5), (19.5, 2)))
    body = f"""
  Box {{
    width: {W}; height: {H}; background: "{paper}"
    Box {{ width: 356; height: 213; offset: [14, 75]; radius: 32; clip: true; background: {ground}
{tiled(view, 356, 213)} }}
    Box {{ width: 356; height: 63; offset: [14, 300]
{tiled(wellview, 356, 63)} }}
    Box {{ width: 178; height: 213; offset: [103, 450]
{tiled(ringview, 172, 213)} }}
    Box {{ width: 356; height: 84; offset: [14, 675]
      Row {{ fill: true; align: center; gap: 12; {dock} }} }}
    Box {{ width: 356; height: 48; offset: [14, 771]; radius: 25.6; background: {ground}
      Text {{ text: "claude"; offset: [12, 16]; fontSize: 14; color: accent }}
      Canvas {{ width: 10; height: 10; offset: [51, 20]; line(2, 3.5, 5, 6.5, stroke: muted, width: 1.3, cap: round); line(5, 6.5, 8, 3.5, stroke: muted, width: 1.3, cap: round) }}
      Text {{ text: "открыть или спросить claude…"; offset: [70, 15]; fontSize: 15; color: muted }}
      Canvas {{ width: 24; height: 24; offset: [320, 12]; {bars} }} }}
    Text {{ text: "{'14:05' if light else '22:40'}"; offset: [32, 22]; fontSize: 15; color: foreground }}
    Box {{ width: 24; height: 12; radius: 4; offset: [328, 25]; background: alpha(foreground, 0.35)
      Box {{ width: 18; height: 12; radius: 4; background: foreground }} }}
  }}
"""
    text = made + head + well + ring + body
    text = still(text).replace("tileOpacity", "0.55").replace("tileFrost", "0").replace("corners", "1.6")
    # Чего цвет не сказан, у лаунчера цвета его темы, а не этой.
    text = re.sub(r"Text \{(?![^}]*\bcolor:)", "Text { color: foreground;", text)
    for k, v in c.items():
        text = re.sub(rf"\b{k}\b(?!:)", f'"{v}"', text)
    return 'app "снимок" {\n  meta { owl: 29 }\n  fps: 16\n  edge: true\n' + text + "\n}\n"


def main():
    file = WIDGETS / "zz-snimok.owl"
    try:
        for light, name in ((False, "first_ours"), (True, "first_ours_light")):
            file.write_text(app(light))
            said = subprocess.run(["owl-check", str(file)], capture_output=True, text=True)
            print(said.stdout, said.stderr)
            path = re.search(r"\S+\.png", said.stdout)
            if not path:
                sys.exit(1)
            image = Image.open(path[0]).convert("RGB")
            k = image.width / W
            # Над видом приложения его имя.
            paper = image.getpixel((2, image.height // 3))
            top = next(y for y in range(image.height) if image.getpixel((2, y)) == paper)
            # И нижний край вида из-за него не виден: там только обои и полоска жестов.
            whole = Image.new("RGB", (image.width, round(H * k)), paper)
            whole.paste(image.crop((0, top, image.width, min(image.height, top + round(825 * k)))), (0, 0))
            bar = Image.new("L", (round(108 * k) * 4, round(4 * k) * 4))
            ImageDraw.Draw(bar).rounded_rectangle((0, 0, bar.width - 1, bar.height - 1), bar.height // 2, fill=190)
            bar = bar.resize((bar.width // 4, bar.height // 4), Image.LANCZOS)
            whole.paste(colors("ristretto-light" if light else "ristretto")["foreground"], ((whole.width - bar.width) // 2, round(838 * k)), bar)
            whole.resize((540, round(540 * H / W)), Image.LANCZOS).save(OUT / f"{name}.webp", quality=88, method=6)
        # Вид автора — с его снимка для магазина, с эмулятора.
        shot = Image.open(HERE.parent / "fastlane/metadata/android/en-US/images/phoneScreenshots/01.png").convert("RGB")
        shot.crop((172, 241, 910, 1879)).resize((540, round(540 * H / W)), Image.LANCZOS).save(OUT / "first_omarchy.webp", quality=88, method=6)
    finally:
        file.unlink(missing_ok=True)


main()
