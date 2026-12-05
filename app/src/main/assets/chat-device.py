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

def cwd_of(path):
    with open(path, "rb") as f:
        head = f.read(65536)
    m = re.search(rb'"cwd":\s*"((?:[^"\\]|\\.)*)"', head)
    return json.loads(b'"' + m.group(1) + b'"') if m else ""

def main_of(cwd):
    """The repository a folder is of: a git worktree's main one, or the one it's in; None for one that's a repository or in none."""
    home, d = os.path.expanduser("~"), cwd
    while d not in ("/", "", home):
        git = os.path.join(d, ".git")
        if os.path.isdir(git):
            return d if d != cwd else None
        if os.path.isfile(git):
            try:
                with open(git) as f:
                    gitdir = f.read().strip()
            except OSError:
                return None
            if not gitdir.startswith("gitdir:"):
                return None
            gitdir = os.path.normpath(os.path.join(d, gitdir[len("gitdir:"):].strip()))
            return gitdir.split("/.git/worktrees/")[0] if "/.git/worktrees/" in gitdir else None
        d = os.path.dirname(d)
    return None

folders, worktrees = [], {}
print(json.dumps({"home": os.path.expanduser("~")}), flush=True)
for mtime, size, rel in picked:
    path = os.path.join(root, rel)
    cwd = cwd_of(path)
    if cwd and cwd not in worktrees:
        worktrees[cwd] = main_of(cwd)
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
        # Its folder as the phone reads it, from the part brought: a chat may have gone into a worktree later.
        for line in got[:50]:
            m = re.search(r'"cwd":\s*"((?:[^"\\]|\\.)*)"', line)
            if m:
                there = json.loads('"' + m.group(1) + '"')
                if there not in worktrees:
                    worktrees[there] = main_of(there)
                break
    print(json.dumps({"rel": rel, "mtime": mtime, "size": consumed, "reset": reset, "lines": got}, ensure_ascii=False), flush=True)
print(json.dumps({"folders": folders}), flush=True)
for there in ask.get("cwds", []):
    if there not in worktrees:
        worktrees[there] = main_of(there)
print(json.dumps({"worktrees": {k: v for k, v in worktrees.items() if v}}), flush=True)

# A chat run from the phone shows in the Claude app's Code tab there too, to go on with in it: the app lists the chats it
# has a card of, each naming its transcript (cliSessionId). One it has a card of already (begun in it) is left as it is.
cards = os.path.expanduser("~/Library/Application Support/Claude/claude-code-sessions")
mine = [x for x in files if want and x[2].endswith("/" + want)]
if mine and os.path.isdir(cards):
    import glob, time, uuid
    cli = want[:-len(".jsonl")]
    have = glob.glob(os.path.join(cards, "*", "*", "local_*.json"))
    def names(c):
        try:
            with open(c, encoding="utf-8") as f:
                return json.load(f).get("cliSessionId")
        except (OSError, ValueError):
            return None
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
                    "total": was.get("total", 0), "have": was.get("have", 0), "worktrees": was.get("worktrees", {})})
    write("devices.json", {"devices": out})
    return out


def local_cwd(path):
    try:
        with open(path, "rb") as f:
            head = f.read(65536)
    except OSError:
        return ""
    m = re.search(rb'"cwd":\s*"((?:[^"\\]|\\.)*)"', head)
    return json.loads(b'"' + m.group(1) + b'"') if m else ""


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
    # The folders the phone has its chats in (as it reads them: the first of the part here), for the worktrees among them.
    cwds = sorted({c for c in (local_cwd(os.path.join(PROJECTS, rel)) for rel in offsets) if c} - set(device.get("worktrees") or {}))
    ask = base64.b64encode(json.dumps({"more": more, "find": find, "skip": sorted(gone), "cwds": cwds}).encode()).decode()
    found = []
    try:
        p = subprocess.run([SSH, "-T", "-o", "BatchMode=yes", "-o", "ConnectTimeout=10", device["ssh"], "python3 - " + code + " " + (chat or "''") + " " + str(NEWEST) + " " + ask],
                           input=REMOTE.encode(), capture_output=True, timeout=WAIT * 4)
    except subprocess.TimeoutExpired:
        device["error"] = "timeout"
        return device
    except OSError as e:
        device["error"] = str(e)
        return device
    if p.returncode != 0:
        device["error"] = p.stderr.decode("utf-8", "replace").strip()[-300:] or "exit %d" % p.returncode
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
        elif "worktrees" in o:
            device["worktrees"] = dict(device.get("worktrees") or {}, **o["worktrees"])
        elif "total" in o:
            device["total"] = o["total"]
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
    elif what == "put" and len(sys.argv) > 3:
        d = next((d for d in devices if d["ssh"] == sys.argv[2]), None)
        if d:
            put(d, sys.argv[3:])
    else:
        print(__doc__ or "list | sync [SSH [CHAT]] | put SSH FILE...", file=sys.stderr)
        sys.exit(2)


if __name__ == "__main__":
    main()
