#!/usr/bin/env python3
# Fork: Omarchat's chats on the user's other computers (FORK.md, "Claude на другом компьютере").
# The devices are in ~/.config/omalauncher/chat-devices.toml:
#
#   [[device]]
#   name = "Мак"          # as the chat shows it
#   ssh = "mac"           # what `ssh <this>` reaches, a Host of ~/.ssh/config
#   vpn = "tailscale"     # optional: the chat turns Tailscale on for it, and off after
#
# Claude Code runs there over ssh; its transcripts are mirrored into ~/.claude/projects here, so the list, the chat
# widget and the reading of old messages work as for a chat of this phone. A mirror keeps the newest part of each
# (BUDGET), without the pictures' data; it only grows after that.
#
#   chat-device.py list                  what's known, from the file and the last sync (JSON)
#   chat-device.py sync [SSH [CHAT]]     brings the newest chats of each device (or of one, and that chat) here; that chat,
#                                        run from here, gets a card in the Claude app there, to go on with in its Code tab
#   chat-device.py more SSH              brings NEWEST more of its chats, the newest of those not here yet
#   chat-device.py find SSH WORDS        brings the newest NEWEST of its chats that have WORDS anywhere; "found" names them
#   chat-device.py put SSH FILE...       copies files there, into ~/Downloads/Omarchat; prints where they went
#   chat-device.py move-to SSH FILE CWD  a chat of here goes on there, in CWD: its transcript goes there (this one is kept aside)
#   chat-device.py move-from SSH ID CWD  a chat of there goes on here, in CWD: all of it comes, and the Claude app there puts it away
import base64
import json
import os
import re
import subprocess
import sys
import time

HOME = os.path.expanduser("~")
CONFIG = os.path.join(HOME, ".config/omalauncher/chat-devices.toml")
STATE = os.path.join(HOME, ".local/state/omarchat")
PROJECTS = os.path.join(HOME, ".claude/projects")
SSH = os.environ.get("OMARCHAT_SSH", "ssh")
NEWEST = 24
WAIT = 25

# Runs there, with python3 of that computer: what changed since the offsets it's given, as one JSON a line.
REMOTE = r'''
import base64, json, os, re, sys
known = json.loads(base64.b64decode(sys.argv[1]))
want = sys.argv[2] + ".jsonl" if len(sys.argv) > 2 and sys.argv[2] else None
NEWEST, BUDGET, LINE = int(sys.argv[3]), 1500000, 1000000
ask = json.loads(base64.b64decode(sys.argv[4])) if len(sys.argv) > 4 else {}
skip = set(ask.get("skip", []))
root = os.path.expanduser("~/.claude/projects")
files = []
for d in os.listdir(root) if os.path.isdir(root) else []:
    p = os.path.join(root, d)
    if d.startswith(("-tmp", "-private-tmp", "-private-var")) or not os.path.isdir(p):
        continue
    for f in os.listdir(p):
        if f.endswith(".jsonl"):
            try:
                st = os.stat(os.path.join(p, f))
            except OSError:
                continue
            if d + "/" + f not in skip:
                files.append((st.st_mtime, st.st_size, d + "/" + f))
files.sort(reverse=True)
# Those the Claude app there lists (it has a card of), as the user sees them there, and this one; not those bots and queues ran.
# Without the app, all.
import glob
cards = os.path.expanduser("~/Library/Application Support/Claude/claude-code-sessions")
listed, titles = set(), {}
for c in glob.glob(os.path.join(cards, "*", "*", "local_*.json")):
    try:
        with open(c, encoding="utf-8") as f:
            card = json.load(f)
        if not card.get("isArchived"):
            listed.add(card.get("cliSessionId"))
            titles[card.get("cliSessionId")] = card.get("title") or ""
    except (OSError, ValueError):
        pass
if listed:
    if want:
        listed.add(want[:-len(".jsonl")])
    files = [x for x in files if x[2].rsplit("/", 1)[-1][:-len(".jsonl")] in listed]
# Those no longer there (not listed, or deleted): their mirrors go, and come again if they ever are.
if os.path.isdir(root):
    there = {x[2] for x in files}
    print(json.dumps({"hidden": [rel for rel in known if rel not in there]}), flush=True)
picked = files[:NEWEST] + [x for x in files[NEWEST:] if x[2] in known or (want and x[2].endswith("/" + want))]
extra = []
if ask.get("more"):
    extra = [x for x in files if x[2] not in known][:NEWEST]
elif ask.get("find"):
    # grep, newest first, some at once (one grep is slow there: many gigabytes), till there are enough or it's taken long.
    # Bytes, not letters: case-blind matching of a multibyte locale is many times slower, so the usual cases are given instead.
    import subprocess, time
    from concurrent.futures import ThreadPoolExecutor
    until, found = time.time() + 60, set()
    w = ask["find"]
    cases = []
    for v in (w, w.lower(), w.upper(), w[:1].upper() + w[1:].lower()):
        if v not in cases:
            cases += ["-e", v]
    def grep(batch):
        if time.time() > until or len(found) >= NEWEST:
            return
        out = subprocess.run(["grep", "-l", "-F"] + cases + ["--"] + [os.path.join(root, x[2]) for x in batch],
                             capture_output=True, env=dict(os.environ, LC_ALL="C")).stdout.decode("utf-8", "replace")
        found.update(os.path.relpath(f, root) for f in out.splitlines() if f)
    with ThreadPoolExecutor(6) as pool:
        list(pool.map(grep, [files[i:i + 20] for i in range(0, len(files), 20)]))
    extra = [x for x in files if x[2] in found][:NEWEST]
    print(json.dumps({"found": [x[2] for x in extra]}), flush=True)
seen = set(x[2] for x in picked)
picked += [x for x in extra if x[2] not in seen]
print(json.dumps({"total": len(files)}), flush=True)
# The chats Claude Code is at there now, whoever began it (the app, a scheduler, a script): such a chat here isn't cut off,
# and isn't gone on with a second time.
import subprocess
try:
    ps = subprocess.run(["ps", "-axo", "command"], capture_output=True).stdout.decode("utf-8", "replace")
except OSError:
    ps = ""
print(json.dumps({"running": sorted(set(re.findall(r"--(?:session-id|resume)[ =]([0-9a-f-]{36})", ps)))}), flush=True)

def bare(o):
    if isinstance(o, dict):
        return {k: ("" if k == "data" and isinstance(v, str) and len(v) > 1000 else bare(v)) for k, v in o.items()}
    if isinstance(o, list):
        return [bare(v) for v in o]
    return o

def lines(data):
    out = []
    for line in data.split(b"\n"):
        if not line.strip():
            continue
        if len(line) > 20000:
            try:
                line = json.dumps(bare(json.loads(line)), ensure_ascii=False, separators=(",", ":")).encode()
            except ValueError:
                continue
        if len(line) <= LINE:
            out.append(line.decode("utf-8", "replace"))
    return out

def first_of(path):
    """What the user began it with: the part brought may not have it, and the list shows a chat by it."""
    with open(path, "rb") as f:
        for n, raw in enumerate(f):
            if n > 400:
                break
            if not re.search(rb'"type":\s*"user"', raw):
                continue
            try:
                c = (json.loads(raw).get("message") or {}).get("content")
            except ValueError:
                continue
            text = c if isinstance(c, str) else " ".join(x.get("text", "") for x in c or [] if isinstance(x, dict) and x.get("type") == "text")
            if text.strip() and not text.lstrip().startswith("<"):
                return " ".join(text.split())[:200]
    return ""

def cwd_of(path):
    # Its first lines may be long (what it began with, pasted): looked for further, a part at a time.
    head = b""
    with open(path, "rb") as f:
        while len(head) < 4000000:
            part = f.read(262144)
            if not part:
                break
            head += part
            m = re.search(rb'"cwd":\s*"((?:[^"\\]|\\.)*)"', head)
            if m:
                return json.loads(b'"' + m.group(1) + b'"')
    return ""

folders, origins = [], {}
print(json.dumps({"home": os.path.expanduser("~")}), flush=True)
for mtime, size, rel in picked:
    path = os.path.join(root, rel)
    cwd = cwd_of(path)
    # The Claude app's chats begun without a folder are each in one of their own: all one project, as there.
    origins[rel] = {"cwd": cwd.split("/scratch-workspaces/")[0] + "/scratch-workspaces" if "/Claude/scratch-workspaces/" in cwd else cwd,
                    "first": first_of(path), "title": titles.get(rel.rsplit("/", 1)[-1][:-len(".jsonl")], "")}
    if cwd and cwd not in folders and not cwd.startswith(("/tmp", "/private")):
        folders.append(cwd)
    had = known.get(rel, -1)
    if had == size:
        continue
    with open(path, "rb") as f:
        if 0 <= had < size:
            f.seek(had)
            data = f.read()
            reset = False
            start = had
        else:
            start = max(0, size - BUDGET * 3)
            f.seek(start)
            data = f.read()
            reset = True
    end = data.rfind(b"\n") + 1
    if end == 0:
        continue
    consumed = start + end
    data = data[:end]
    if reset and start > 0:
        data = data[data.find(b"\n") + 1:]
    got = lines(data)
    if reset:
        kept, total = [], 0
        for line in reversed(got):
            total += len(line)
            if total > BUDGET and kept:
                break
            kept.append(line)
        got = kept[::-1]
    print(json.dumps({"rel": rel, "mtime": mtime, "size": consumed, "reset": reset, "lines": got}, ensure_ascii=False), flush=True)
print(json.dumps({"folders": folders}), flush=True)
print(json.dumps({"origins": origins}, ensure_ascii=False), flush=True)

# A chat run from the phone shows in the Claude app's Code tab there too, to go on with in it: the app lists the chats it
# has a card of, each naming its transcript (cliSessionId). One it has a card of already (begun in it) is left as it is.
mine = [x for x in files if want and x[2].endswith("/" + want)]
if mine and os.path.isdir(cards):
    import time, uuid
    cli = want[:-len(".jsonl")]
    have = glob.glob(os.path.join(cards, "*", "*", "local_*.json"))
    def names(c):
        try:
            with open(c, encoding="utf-8") as f:
                return json.load(f).get("cliSessionId")
        except (OSError, ValueError):
            return None
    # One put away when it went on elsewhere, and back here now: out again.
    for c in have:
        if names(c) == cli:
            try:
                with open(c, encoding="utf-8") as f:
                    card = json.load(f)
                if card.get("isArchived"):
                    card["isArchived"] = False
                    with open(c + ".part", "w", encoding="utf-8") as f:
                        json.dump(card, f, ensure_ascii=False, indent=2)
                    os.replace(c + ".part", c)
            except (OSError, ValueError):
                pass
    if have and not any(names(c) == cli for c in have):
        path = os.path.join(root, mine[0][2])
        cwd = cwd_of(path) or os.path.expanduser("~")
        title, first, last = "", "", ""
        with open(path, "rb") as f:
            for raw in f:
                try:
                    o = json.loads(raw)
                except ValueError:
                    continue
                t = o.get("type")
                if t in ("custom-title", "ai-title"):
                    title = o.get("customTitle") or o.get("aiTitle") or title
                elif t == "assistant":
                    last = o.get("uuid") or last
                elif t == "user" and not first:
                    c = (o.get("message") or {}).get("content")
                    text = c if isinstance(c, str) else " ".join(x.get("text", "") for x in c or [] if isinstance(x, dict))
                    if text.strip() and not text.lstrip().startswith("<"):
                        first = " ".join(text.split())[:60]
        at = int(mine[0][0] * 1000)
        sid = "local_" + str(uuid.uuid4())
        card = {"recordKind": "ccd", "sessionId": sid, "cliSessionId": cli, "cwd": cwd, "originCwd": cwd,
                "gitAnchorsFolderRealpath": cwd, "folderPlace": {"cwd": cwd, "realPath": os.path.realpath(cwd)},
                "createdAt": at, "lastActivityAt": at, "lastFocusedAt": at, "lastTurnEdgeAt": at, "isArchived": False,
                "title": title or first or "Omarchat", "titleSource": "auto", "permissionMode": "default",
                "enabledMcpTools": {}, "lastAssistantCliSessionId": cli}
        if last:
            card["lastAssistantUuid"] = last
        # Next to the newest, which is of the account the app is signed in to now.
        into = os.path.dirname(max(have, key=os.path.getmtime))
        part = os.path.join(into, sid + ".json.part")
        with open(part, "w", encoding="utf-8") as f:
            json.dump(card, f, ensure_ascii=False, indent=2)
        os.replace(part, os.path.join(into, sid + ".json"))
'''


def config():
    try:
        import tomllib

        with open(CONFIG, "rb") as f:
            return [d for d in tomllib.load(f).get("device", []) if d.get("ssh") and d.get("name")]
    except (OSError, ValueError, ImportError):
        return []


def state_file(name):
    return os.path.join(STATE, name)


def read(name, default):
    try:
        with open(state_file(name)) as f:
            return json.load(f)
    except (OSError, ValueError):
        return default


def write(name, value):
    os.makedirs(STATE, exist_ok=True)
    tmp = state_file(name + ".tmp")
    with open(tmp, "w") as f:
        json.dump(value, f, ensure_ascii=False)
    os.replace(tmp, state_file(name))


def known_devices():
    """The file's, with what the last sync learned of each."""
    old = {d.get("ssh"): d for d in read("devices.json", {}).get("devices", [])}
    out = []
    for d in config():
        was = old.get(d["ssh"], {})
        out.append({"name": d["name"], "ssh": d["ssh"], "vpn": d.get("vpn", ""), "home": was.get("home", d.get("home", "")),
                    "folders": was.get("folders", []), "ok": was.get("ok", 0), "error": was.get("error", ""),
                    "total": was.get("total", 0), "have": was.get("have", 0), "running": was.get("running", [])})
    write("devices.json", {"devices": out})
    return out


ORIGIN = "omarchat-origin"


def begun_in(path, origin, bump):
    """
    The folder it was begun in, as its first line: the part brought here may be of later, when Claude had gone elsewhere, and the
    list puts a chat in the project it was begun in, as Claude Code does. Claude reads no line of a type it doesn't know.
    """
    line = json.dumps(dict({"type": ORIGIN}, **{k: v for k, v in origin.items() if v}), ensure_ascii=False)
    try:
        with open(path, encoding="utf-8") as f:
            first = f.readline()
            if first.rstrip("\n") == line:
                return
            rest = f.read()
        if ORIGIN not in first:
            rest = first + rest
        at = os.path.getmtime(path)
        with open(path + ".part", "w", encoding="utf-8") as f:
            f.write(line + "\n" + rest)
        os.replace(path + ".part", path)
        # One that was here already a second on, so the list, which knows a chat by its file's time, reads it again.
        at += 1 if bump else 0
        os.utime(path, (at, at))
    except OSError:
        pass


def sync(device, chat="", more=False, find=""):
    offsets_name = "offsets-" + device["ssh"].replace("/", "_") + ".json"
    offsets = read(offsets_name, {})
    # One deleted here stays deleted: it isn't brought again.
    gone = set(read("gone.json", []))
    for rel in list(offsets):
        if not os.path.exists(os.path.join(PROJECTS, rel)):
            gone.add(rel)
            del offsets[rel]
    code = base64.b64encode(json.dumps(offsets).encode()).decode()
    ask = base64.b64encode(json.dumps({"more": more, "find": find, "skip": sorted(gone)}).encode()).decode()
    found, origins, written = [], {}, set()
    try:
        p = subprocess.run([SSH, "-T", "-o", "BatchMode=yes", "-o", "ConnectTimeout=10", device["ssh"], "python3 - " + code + " " + (chat or "''") + " " + str(NEWEST) + " " + ask],
                           input=REMOTE.encode(), capture_output=True, timeout=WAIT * 4)
    except subprocess.TimeoutExpired:
        device["error"] = "timeout"
        device["running"] = []
        return device
    except OSError as e:
        device["error"] = str(e)
        device["running"] = []
        return device
    if p.returncode != 0:
        device["error"] = p.stderr.decode("utf-8", "replace").strip()[-300:] or "exit %d" % p.returncode
        device["running"] = []
        return device
    for raw in p.stdout.decode("utf-8", "replace").splitlines():
        try:
            o = json.loads(raw)
        except ValueError:
            continue
        if "home" in o:
            device["home"] = o["home"]
        elif "folders" in o:
            device["folders"] = o["folders"][:12]
        elif "hidden" in o:
            # Not listed there, or deleted: its mirror goes, and comes again if it ever is.
            for rel in o["hidden"]:
                if ".." in rel or rel.startswith("/"):
                    continue
                try:
                    os.remove(os.path.join(PROJECTS, rel))
                except OSError:
                    pass
                offsets.pop(rel, None)
        elif "origins" in o:
            origins = o["origins"]
        elif "total" in o:
            device["total"] = o["total"]
        elif "running" in o:
            device["running"] = o["running"]
        elif "found" in o:
            found = [r.rsplit("/", 1)[-1][:-len(".jsonl")] for r in o["found"] if r not in gone]
        elif "rel" in o:
            rel = o["rel"]
            if rel in gone or ".." in rel or rel.startswith("/"):
                continue
            path = os.path.join(PROJECTS, rel)
            os.makedirs(os.path.dirname(path), exist_ok=True)
            text = "".join(line + "\n" for line in o["lines"])
            with open(path, "w" if o["reset"] else "a", encoding="utf-8") as f:
                f.write(text)
            os.utime(path, (o["mtime"], o["mtime"]))
            offsets[rel] = o["size"]
            written.add(rel)
    for rel, origin in origins.items():
        if rel in offsets and origin.get("cwd"):
            begun_in(os.path.join(PROJECTS, rel), origin, rel not in written)
    write(offsets_name, offsets)
    write("gone.json", sorted(gone))
    device["have"] = len(offsets)
    device["ok"] = int(time.time())
    device["error"] = ""
    if find:
        device["found"] = found
    return device


def put(device, files):
    there = []
    for f in files:
        name = os.path.basename(f)
        try:
            data = open(f, "rb")
        except OSError:
            there.append("")
            continue
        with data:
            p = subprocess.run([SSH, "-T", "-o", "BatchMode=yes", "-o", "ConnectTimeout=10", device["ssh"],
                                "mkdir -p ~/Downloads/Omarchat && cat > ~/Downloads/Omarchat/" + quote(name) + " && echo ~/Downloads/Omarchat/" + quote(name)],
                               stdin=data, capture_output=True, timeout=WAIT * 4)
        there.append(p.stdout.decode().strip() if p.returncode == 0 else "")
    print(json.dumps(there, ensure_ascii=False))


def encoded(cwd):
    """The folder of ~/.claude/projects Claude Code keeps a chat begun in [cwd] in."""
    return re.sub(r"[^A-Za-z0-9]", "-", cwd)


def moved(lines, cwd):
    """A chat's lines, all in [cwd]: the folders it was in are of the other computer."""
    out = []
    for line in lines.splitlines():
        if not line.strip():
            continue
        if '"cwd"' in line:
            try:
                o = json.loads(line)
            except ValueError:
                out.append(line)
                continue
            if o.get("type") == ORIGIN:
                continue
            if "cwd" in o:
                o["cwd"] = cwd
                line = json.dumps(o, ensure_ascii=False, separators=(",", ":"))
        out.append(line)
    return "".join(line + "\n" for line in out)


# There: a chat's whole transcript, and the Claude app's card of it put away (it went on elsewhere).
TAKE = r'''
import glob, json, os, sys
cli = sys.argv[1]
found = glob.glob(os.path.expanduser("~/.claude/projects/*/" + cli + ".jsonl"))
if not found:
    sys.exit(3)
with open(max(found, key=os.path.getmtime), "rb") as f:
    sys.stdout.buffer.write(f.read())
for c in glob.glob(os.path.expanduser("~/Library/Application Support/Claude/claude-code-sessions/*/*/local_*.json")):
    try:
        with open(c, encoding="utf-8") as f:
            card = json.load(f)
    except (OSError, ValueError):
        continue
    if card.get("cliSessionId") == cli and not card.get("isArchived"):
        card["isArchived"] = True
        with open(c + ".part", "w", encoding="utf-8") as f:
            json.dump(card, f, ensure_ascii=False, indent=2)
        os.replace(c + ".part", c)
'''


def move_to(device, path, cwd):
    cli = os.path.basename(path)[:-len(".jsonl")]
    try:
        with open(path, encoding="utf-8") as f:
            text = moved(f.read(), cwd)
    except OSError:
        return False
    into = "~/.claude/projects/" + encoded(cwd)
    p = subprocess.run([SSH, "-T", "-o", "BatchMode=yes", "-o", "ConnectTimeout=10", device["ssh"],
                        "mkdir -p " + into + " && cat > " + into + "/" + quote(cli + ".jsonl")],
                       input=text.encode(), capture_output=True, timeout=WAIT * 4)
    if p.returncode != 0:
        return False
    # Kept aside, not deleted: it's the user's.
    aside = os.path.join(STATE, "moved")
    os.makedirs(aside, exist_ok=True)
    os.replace(path, os.path.join(aside, cli + ".jsonl"))
    # Once brought here from there, it was kept from coming again; it's of there now.
    write("gone.json", sorted(r for r in read("gone.json", []) if not r.endswith("/" + cli + ".jsonl")))
    sync(device, cli)
    return True


def move_from(device, cli, cwd):
    if not re.fullmatch(r"[0-9a-fA-F-]{8,64}", cli):
        return False
    p = subprocess.run([SSH, "-T", "-o", "BatchMode=yes", "-o", "ConnectTimeout=10", device["ssh"], "python3 - " + cli],
                       input=(TAKE + "\n").encode(), capture_output=True, timeout=WAIT * 8)
    if p.returncode != 0 or not p.stdout:
        return False
    into = os.path.join(PROJECTS, encoded(cwd))
    os.makedirs(into, exist_ok=True)
    target = os.path.join(into, cli + ".jsonl")
    with open(target + ".part", "w", encoding="utf-8") as f:
        f.write(moved(p.stdout.decode("utf-8", "replace"), cwd))
    os.replace(target + ".part", target)
    # Its mirror goes, and isn't brought again: it's a chat of here now.
    offsets_name = "offsets-" + device["ssh"].replace("/", "_") + ".json"
    offsets = read(offsets_name, {})
    gone = set(read("gone.json", []))
    for rel in [r for r in offsets if r.endswith("/" + cli + ".jsonl")]:
        if os.path.join(PROJECTS, rel) != target:
            try:
                os.remove(os.path.join(PROJECTS, rel))
            except OSError:
                pass
            gone.add(rel)
        del offsets[rel]
    write(offsets_name, offsets)
    write("gone.json", sorted(gone))
    return True


def quote(s):
    return "'" + s.replace("'", "'\\''") + "'"


def main():
    what = sys.argv[1] if len(sys.argv) > 1 else "list"
    devices = known_devices()
    if what == "list":
        print(json.dumps({"devices": devices}, ensure_ascii=False))
    elif what == "sync":
        which = sys.argv[2] if len(sys.argv) > 2 else ""
        chat = sys.argv[3] if len(sys.argv) > 3 else ""
        for d in devices:
            if not which or d["ssh"] == which:
                sync(d, chat)
        write("devices.json", {"devices": devices})
        print(json.dumps({"devices": devices}, ensure_ascii=False))
    elif what in ("more", "find") and len(sys.argv) > (3 if what == "find" else 2):
        d = next((d for d in devices if d["ssh"] == sys.argv[2]), None)
        if d:
            sync(d, more=what == "more", find=" ".join(sys.argv[3:]) if what == "find" else "")
            found = d.pop("found", [])
            write("devices.json", {"devices": devices})
            print(json.dumps({"devices": devices, "found": found}, ensure_ascii=False))
    elif what in ("move-to", "move-from") and len(sys.argv) > 4:
        d = next((d for d in devices if d["ssh"] == sys.argv[2]), None)
        ok = bool(d) and (move_to(d, sys.argv[3], sys.argv[4]) if what == "move-to" else move_from(d, sys.argv[3], sys.argv[4]))
        write("devices.json", {"devices": devices})
        print(json.dumps({"ok": ok, "devices": devices}, ensure_ascii=False))
    elif what == "put" and len(sys.argv) > 3:
        d = next((d for d in devices if d["ssh"] == sys.argv[2]), None)
        if d:
            put(d, sys.argv[3:])
    else:
        print(__doc__ or "list | sync [SSH [CHAT]] | put SSH FILE...", file=sys.stderr)
        sys.exit(2)


if __name__ == "__main__":
    main()
