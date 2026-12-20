#!/usr/bin/env python3
"""Fork: a chat with Codex, spoken as Claude Code speaks it (claude -p, stream-json both ways).

The launcher's chat starts this in place of `claude` and knows no difference: here is `codex app-server`, what comes from
the chat becomes its calls, and what it tells becomes Claude Code's events. The chat is written down in Claude Code's
format in its place, so the list, the search, the changes and the branches work as they do, and Claude can go on with it.

  codex-chat.py run '{"id":…,"cwd":…,"mode":…,"model":…,"effort":…,"prompt":…}'
  codex-chat.py about                  its models and limits
  codex-chat.py delete <chat id>

Codex's sandbox can't work under proot, so it asks of each command and edit (`untrusted`) and runs what's agreed to
without one. It's never given another policy. app/src/shots/python/codex-chat-test.py tries all of it on a made-up Codex.
"""

import datetime
import json
import os
import queue
import re
import subprocess
import sys
import threading
import uuid

HOME = os.path.expanduser("~")
KEPT = os.environ.get("CODEX_CHAT_STATE") or os.path.join(HOME, ".local/state/claude-chats/codex")
PROJECTS = os.environ.get("CODEX_CHAT_PROJECTS") or os.path.join(HOME, ".claude/projects")
CODEX = os.environ.get("CODEX_CHAT_PROGRAM") or "codex"
AGENT = "codex"  # acp-chat.py has others
FILES_MARK = "\n\nВложения (открой и посмотри их):\n"
PICTURES = (".png", ".jpg", ".jpeg", ".gif", ".webp")
STOPPED = "[Request interrupted by user]"
# With nothing said besides: no news once it's done.
NO = "The user said no to this. "
MODES = ("default", "acceptEdits", "plan")

# How much of a chat that Codex hasn't seen goes to it, in letters.
TOLD = 240_000
TOLD_RESULT = 1_500
TOLD_WORK = 10_000


def compact(o):
    return json.dumps(o, ensure_ascii=False, separators=(",", ":"))


def now():
    return datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%S.%f")[:-3] + "Z"


# --- What's agreed to without asking: only what reads, as Claude Code has it ---

READERS = set("ls cat head tail wc pwd grep egrep fgrep rg stat du df basename dirname realpath readlink nl cut tr diff cmp id whoami uname true echo printf cd test which".split())
GIT_READS = set("status log diff show rev-parse".split())
GIT_FLAGS = re.compile(r"^(--(oneline|stat|shortstat|numstat|name-only|name-status|short|porcelain|cached|staged|no-color|no-pager|graph|decorate|all|show-toplevel|abbrev-ref|branch|no-ext-diff|no-textconv)|-[0-9]+|-n|-n[0-9]+|-s|-p|-b|-sb|-u|--)$")
SECRETS = re.compile(r"\.ssh|\.gnupg|\.netrc|\.env\b|auth\.json|credential|secret|token|passw|\.pem\b|\.key\b|id_rsa|id_ed25519|/proc/[^ ]*environ", re.I)


def words_of(command):
    """The command's simple commands as lists of words, or None when there's more to it than words, quotes, && and |."""
    command = re.sub(r"(?<=\s)(2>\s?/dev/null|2>&1)(?=\s|$)", "", command.strip())
    all_, words, word, began = [], [], "", False
    i = 0
    while i < len(command):
        c = command[i]
        if c == "'":
            end = command.find("'", i + 1)
            if end < 0:
                return None
            word += command[i + 1 : end]
            began, i = True, end
        elif c == '"':
            end = command.find('"', i + 1)
            if end < 0 or re.search(r"[$`\\!]", command[i + 1 : end]):
                return None
            word += command[i + 1 : end]
            began, i = True, end
        elif c in " \t":
            if began:
                words.append(word)
            word, began = "", False
        elif c in "|&;":
            if c == "&":
                if command[i + 1 : i + 2] != "&":
                    return None
                i += 1
            elif c == "|" and command[i + 1 : i + 2] in ("|", "&"):
                if command[i + 1] == "&":
                    return None
                i += 1
            if began:
                words.append(word)
            if not words:
                return None
            all_.append(words)
            words, word, began = [], "", False
        elif c == "<" and re.match(r"<\s?(?!/dev/)[\w./]", command[i:]) and not began:
            # A file to read from: one more word.
            pass
        elif c in "$`(){}<>\\#!~\n\r":
            return None
        else:
            word += c
            began = True
        i += 1
    if began:
        words.append(word)
    if words:
        all_.append(words)
    return all_ or None


def only_reads(command):
    if SECRETS.search(command):
        return False
    commands = words_of(command)
    return bool(commands) and all(reads(w) for w in commands)


def reads(words):
    name, rest = words[0], words[1:]
    flags = [w for w in rest if w.startswith("-") and w != "-"]
    if name == "rg":
        return not any(re.match(r"--(pre|hostname-bin|search-zip)", f) or re.match(r"-[a-zA-Z]*z", f) for f in flags)
    if name == "find":
        return not any(re.match(r"-(exec|ok|delete|fprint|fls)", f) for f in flags)
    if name == "sed":
        return len(rest) >= 2 and rest[0] == "-n" and bool(re.fullmatch(r"\d+(,(\d+|\$))?p", rest[1])) and not any(f.startswith("-") for f in rest[2:])
    if name == "date":
        return not rest or len(rest) == 1 and rest[0].startswith("+")
    if name == "git":
        while rest[:1] == ["--no-pager"]:
            rest = rest[1:]
        return bool(rest) and rest[0] in GIT_READS and all(GIT_FLAGS.match(w) for w in rest[1:] if w.startswith("-"))
    if name == "printf":
        return "-v" not in rest
    return name in READERS


def unwrapped(command):
    """Codex tells of `/bin/bash -lc '…'`; what's inside is the command."""
    m = re.match(r"^(?:/usr)?(?:/bin/)?(?:ba|z|da)?sh -l?c (.*)$", command, re.S)
    if not m:
        return command
    import shlex

    try:
        parts = shlex.split(m.group(1))
    except ValueError:
        return command
    return parts[0] if len(parts) == 1 else command


# --- What a change of files is in Claude Code's words ---


def edits_of(change, cwd):
    path = change.get("path") or ""
    if not path.startswith("/"):
        path = os.path.normpath(os.path.join(cwd, path))
    kind = change.get("kind") or {}
    kind, moved = (kind, None) if isinstance(kind, str) else (kind.get("type"), kind.get("move_path"))
    diff = change.get("diff") or ""
    if kind == "add":
        if diff.startswith("@@") or diff.startswith("--- "):
            diff = "\n".join(line[1:] for line in diff.splitlines() if line.startswith("+") and not line.startswith("+++")) + "\n"
        return [("Write", {"file_path": path, "content": diff})]
    if kind == "delete":
        return [("Bash", {"command": "rm " + shell(path)})]
    all_, old, new = [], [], []

    def hunk():
        if old != new:
            all_.append(("Edit", {"file_path": path, "old_string": "\n".join(old), "new_string": "\n".join(new)}))
        old.clear()
        new.clear()

    begun = False
    for line in diff.splitlines():
        if line.startswith("@@"):
            hunk()
            begun = True
        elif not begun and line.startswith(("--- ", "+++ ")) or line.startswith("\\"):
            continue
        elif line.startswith("-"):
            old.append(line[1:])
        elif line.startswith("+"):
            new.append(line[1:])
        else:
            old.append(line[1:])
            new.append(line[1:])
    hunk()
    if moved:
        all_.append(("Bash", {"command": "mv " + shell(path) + " " + shell(moved)}))
    return all_ or [("Edit", {"file_path": path, "old_string": "", "new_string": ""})]


def shell(word):
    return word if re.fullmatch(r"[\w./-]+", word) else "'" + word.replace("'", "'\\''") + "'"


def result_text(content):
    if isinstance(content, str):
        return content
    if not isinstance(content, list):
        return "" if content is None else compact(content)
    return "\n".join(c.get("text", "") if isinstance(c, dict) and "text" in c else "" if isinstance(c, dict) and c.get("type") == "image" else c if isinstance(c, str) else compact(c) for c in content).strip()


# --- The chat as it's written down ---


class Transcript:
    def __init__(self, chat, cwd):
        self.id, self.cwd = chat, cwd
        self.path = find(chat) or os.path.join(PROJECTS, re.sub(r"[^a-zA-Z0-9]", "-", cwd), chat + ".jsonl")
        self.last = last_uuid(self.path)

    def line(self, type_, message, uuid_=None, **more):
        o = dict(parentUuid=self.last, isSidechain=False, type=type_, message=message, uuid=uuid_ or str(uuid.uuid4()), timestamp=now(), **more)
        o.update(userType="external", entrypoint="sdk-cli", cwd=self.cwd, sessionId=self.id, version="2.1.332", gitBranch="HEAD", agent=AGENT)
        self.last = o["uuid"]
        self.raw(o)
        return o["uuid"]

    def raw(self, o):
        os.makedirs(os.path.dirname(self.path), exist_ok=True)
        with open(self.path, "a", encoding="utf-8") as f:
            f.write(compact(o) + "\n")


def find(chat):
    for folder in os.listdir(PROJECTS) if os.path.isdir(PROJECTS) else []:
        path = os.path.join(PROJECTS, folder, chat + ".jsonl")
        if os.path.isfile(path):
            return path
    return None


SAID = ("user", "assistant", "attachment")


def lines_of(path):
    """Those that follow one another; the rest is Claude Code's own notes."""
    if not path or not os.path.isfile(path):
        return
    with open(path, encoding="utf-8", errors="replace") as f:
        for line in f:
            if '"parentUuid":' not in line or '"isSidechain":true' in line:
                continue
            try:
                o = json.loads(line)
            except ValueError:
                continue
            if o.get("uuid"):
                yield o


def last_uuid(path):
    last = None
    for o in lines_of(path):
        last = o["uuid"]
    return last


def chain(path, last):
    """What leads up to [last]: a message changed by the user leaves what came of it before in the file."""
    all_ = list(lines_of(path))
    by = {o["uuid"]: o for o in all_}
    kept, at = set(), last
    while at in by and at not in kept:
        kept.add(at)
        at = by[at].get("parentUuid")
    blocks = lambda o: [b for b in (o.get("message") or {}).get("content") or [] if isinstance(b, dict)] if isinstance((o.get("message") or {}).get("content"), list) else []
    # Of steps taken at once, only one has its result in the line.
    steps = {b.get("id") for o in all_ if o.get("uuid") in kept for b in blocks(o) if b.get("type") == "tool_use"}
    return [o for o in all_ if o.get("type") in SAID and (o["uuid"] in kept or any(b.get("tool_use_id") in steps for b in blocks(o)))]


def history(path, last):
    """What the chat is up to [last], for a Codex that hasn't been in it: words as they were said, and the work between them in short."""
    all_ = []

    def add(role, text):
        text = text.strip()
        if not text:
            return
        if all_ and all_[-1][0] == role:
            all_[-1][1] += "\n" + text
        else:
            all_.append([role, text])

    for o in chain(path, last):
        message = o.get("message") or {}
        content = message.get("content")
        if o.get("type") == "attachment":
            a = o.get("attachment") or {}
            if a.get("type") == "queued_command":
                add("user", result_text(a.get("prompt")))
            continue
        if o.get("isCompactSummary"):
            # What was before is told in it.
            all_.clear()
            add("user", result_text(content))
            all_[0][0] = "summary"
            continue
        if o.get("isMeta") or o.get("isApiErrorMessage"):
            continue
        if isinstance(content, str):
            content = [{"type": "text", "text": content}]
        for block in content or []:
            kind = block.get("type")
            if kind == "text" and not (o["type"] == "user" and block["text"].startswith("<") and "-reminder>" in block["text"][:60]):
                add(o["type"], block["text"])
            elif kind == "tool_use":
                given = block.get("input") or {}
                what = given.get("command") or given.get("file_path") or compact(given)
                add("work", f"- {block.get('name')}: {what[:TOLD_RESULT]}")
            elif kind == "tool_result":
                got = result_text(block.get("content")).strip()
                add("work", "  " + (got if len(got) <= TOLD_RESULT else got[:TOLD_RESULT] + " …").replace("\n", "\n  "))
    summary = [("user", text) for role, text in all_[:1] if role == "summary"]
    all_ = all_[len(summary) :]
    left, kept = TOLD - sum(len(text) for _, text in summary), []
    for role, text in reversed(all_):
        if role == "work" and len(text) > TOLD_WORK:
            # What came of it last is what matters.
            text = "…" + text[-TOLD_WORK:]
        if len(text) > left:
            break
        left -= len(text)
        kept.append((role, text))
    kept.reverse()
    cut = len(kept) < len(all_)
    kept = summary + kept
    if cut:
        kept.insert(len(summary), ("user", "(What was said before this in the chat is left out: it's too long.)"))
    items = []
    for role, text in kept:
        if role == "work":
            role, text = "user", "<earlier_work>\nNot the user's words: what was done at this point of the chat, and what came of it.\n" + text + "\n</earlier_work>"
        items.append({"type": "message", "role": role, "content": [{"type": "output_text" if role == "assistant" else "input_text", "text": text}]})
    return items


def state_file(chat):
    return os.path.join(KEPT, chat + ".json")


def state_of(chat):
    try:
        with open(state_file(chat)) as f:
            return json.load(f)
    except (OSError, ValueError):
        return {}


# --- Codex ---


class Server:
    """`codex app-server`: calls answered by [then], and the rest into the queue."""

    def __init__(self, to):
        self.p = subprocess.Popen([CODEX, "app-server"], stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True, encoding="utf-8", errors="replace")
        self.calls, self.n, self.to, self.complaints = {}, 0, to, []
        threading.Thread(target=self.read, daemon=True).start()
        threading.Thread(target=self.complain, daemon=True).start()
        self.call("initialize", {"clientInfo": {"name": "omalauncher_chat", "title": "Omalauncher", "version": "1"}, "capabilities": {"experimentalApi": True}})
        self.send({"method": "initialized"})

    def read(self):
        for line in self.p.stdout:
            try:
                self.to.put(("codex", json.loads(line)))
            except ValueError:
                pass
        self.to.put(("gone", self.p.wait()))

    def complain(self):
        for line in self.p.stderr:
            self.complaints.append(line.rstrip())
            del self.complaints[:-10]

    def send(self, o):
        try:
            self.p.stdin.write(compact(o) + "\n")
            self.p.stdin.flush()
        except (OSError, ValueError):
            pass

    def call(self, method, params=None, then=None):
        self.n += 1
        self.calls[self.n] = then
        self.send({"id": self.n, "method": method, "params": params or {}})

    def answered(self, o):
        then = self.calls.pop(o.get("id"), None)
        if then:
            then(o.get("result"), (o.get("error") or {}).get("message") if "error" in o else None)


class Chat:
    def __init__(self, given):
        self.q = queue.Queue()
        self.cwd = given.get("cwd") or HOME
        if not os.path.isdir(self.cwd) or not os.access(self.cwd, os.X_OK):
            self.cwd = HOME
        os.chdir(self.cwd)
        self.new = not given.get("id")
        self.id = given.get("id") or str(uuid.uuid4())
        self.mode = given.get("mode") if given.get("mode") in MODES else "default"
        self.model, self.effort = given.get("model") or None, given.get("effort") or None
        self.prompt = given.get("prompt") or ""
        self.said = Transcript(self.id, os.environ.get("CODEX_CHAT_CWD") or self.cwd)
        if given.get("at"):
            self.said.last = given["at"]
        self.thread = None  # known to Codex
        self.opening = False
        self.waits = []  # said, and not read yet
        self.turn = None
        self.working = False  # from the first words to the result
        self.steered = {}  # on its way to it
        self.stopping = None
        self.compacting = False
        self.items = {}
        self.told = set()
        self.done = set()  # with a result: Codex may tell of a stopped one again later
        self.reply = ""
        self.plan_text = None
        self.plan_ask = None
        self.after = None
        self.asks = {}  # ours -> (codex's id, method, params)
        self.asked = 0
        self.deny_words = []
        self.hidden = set()  # said by this, not by the user
        self.error = None
        self.used = None
        self.spent = {}
        self.began_as = ""  # its model, as Codex says
        self.limits = {}
        self.models = None
        self.models_wait = []
        self.greeted = False
        self.codex = Server(self.q)
        self.codex.call("model/list", {}, self.got_models)
        self.codex.call("account/rateLimits/read", {}, lambda r, e: self.limited((r or {}).get("rateLimits")))

    # Out, as Claude Code says it.

    def out(self, **o):
        o.setdefault("session_id", self.id)
        sys.stdout.write(compact(o) + "\n")
        sys.stdout.flush()

    def event(self, **e):
        self.out(type="stream_event", event=e, parent_tool_use_id=None)

    def system(self, subtype, **o):
        self.out(type="system", subtype=subtype, **o)

    def run(self):
        threading.Thread(target=self.listen, daemon=True).start()
        while True:
            where, o = self.q.get()
            if where == "over":
                break
            if where == "gone":
                why = "\n".join(self.codex.complaints[-4:]) or "Codex has ended"
                print(why, file=sys.stderr, flush=True)
                sys.exit(o if o and o > 0 else 1)
            try:
                if where == "chat":
                    self.heard(o)
                elif "method" in o:
                    self.asked_by(o) if "id" in o else self.told_of(o["method"], o.get("params") or {})
                else:
                    self.codex.answered(o)
            except Exception as e:  # One line it can't read is no reason to lose the chat.
                print(f"codex-chat: {type(e).__name__}: {e}", file=sys.stderr, flush=True)
                if os.environ.get("CODEX_CHAT_STATE"):
                    import traceback

                    traceback.print_exc()
        self.codex.p.terminate()

    def listen(self):
        for line in sys.stdin:
            try:
                self.q.put(("chat", json.loads(line)))
            except ValueError:
                pass
        self.q.put(("over", None))

    # In, from the chat.

    def heard(self, o):
        kind = o.get("type")
        if kind == "user":
            self.say(o.get("uuid") or str(uuid.uuid4()), result_text((o.get("message") or {}).get("content")))
        elif kind == "control_request":
            self.control(o.get("request_id"), o.get("request") or {})
        elif kind == "control_response":
            r = o.get("response") or {}
            self.answer(r.get("request_id"), r.get("response") or {})

    def control(self, id_, r):
        what = r.get("subtype")

        def yes(**o):
            self.out(type="control_response", response={"subtype": "success", "request_id": id_, "response": o})

        def no(why="not supported"):
            self.out(type="control_response", response={"subtype": "error", "request_id": id_, "error": why})

        if what == "initialize":
            if self.models is None:
                self.models_wait.append(lambda: yes(models=self.models, commands=[]))
            else:
                yes(models=self.models, commands=[])
        elif what == "interrupt":
            self.stop()
            yes()
        elif what == "set_permission_mode":
            if r.get("mode") not in MODES:
                return no("Codex has no such mode")
            self.mode = r["mode"]
            yes(mode=self.mode)
        elif what == "set_model":
            self.model = None if r.get("model") in (None, "", "default") else r["model"]
            yes()
        elif what == "apply_flag_settings":
            self.effort = (r.get("settings") or {}).get("effortLevel") or None
            yes()
        elif what == "cancel_async_message":
            before = len(self.waits)
            self.waits = [w for w in self.waits if w[0] != r.get("message_uuid")]
            yes(cancelled=len(self.waits) < before)
        elif what == "background_tasks":
            self.steer()
            yes()
        elif what == "rename_session":
            title = (r.get("title") or "").strip()
            if os.path.isfile(self.said.path):
                self.said.raw({"type": "custom-title", "customTitle": title, "sessionId": self.id})
            if self.thread:
                self.codex.call("thread/name/set", {"threadId": self.thread, "name": title})
            yes()
        elif what == "get_context_usage":
            if not self.used:
                return no("not known yet")
            used, room = self.used
            yes(percentage=min(100, round(used * 100 / room)) if room else -1, totalTokens=used, model=self.model_now(), maxTokens=room)
        elif what == "get_usage":
            yes(rate_limits=self.limits) if self.limits else no("not known yet")
        else:
            no()

    def model_now(self):
        return self.model or next((m["of"] for m in self.models or [] if m["value"] == "default"), "") or self.began_as

    def got_models(self, r, error):
        all_ = [m for m in (r or {}).get("data", []) if not m.get("hidden")]
        self.models = []
        for m in all_:
            efforts = [e.get("reasoningEffort") for e in m.get("supportedReasoningEfforts") or []]
            name = m.get("displayName") or m["id"]
            if m.get("isDefault"):
                self.models.insert(0, {"value": "default", "displayName": "Default", "description": name + " · " + (m.get("description") or ""), "supportedEffortLevels": efforts, "of": m["id"]})
            self.models.append({"value": m["id"], "displayName": name, "description": m.get("description") or "", "supportedEffortLevels": efforts})
        if not self.models:
            self.models = None
            self.models_wait.clear()
            return
        for then in self.models_wait:
            then()
        self.models_wait.clear()

    def limited(self, r):
        for window in ((r or {}).get("primary"), (r or {}).get("secondary")):
            if not window:
                continue
            minutes = window.get("windowDurationMins") or 0
            name = "five_hour" if minutes <= 24 * 60 else "seven_day"
            at = window.get("resetsAt")
            self.limits[name] = {
                "utilization": window.get("usedPercent") or 0,
                "resets_at": datetime.datetime.fromtimestamp(at, datetime.timezone.utc).isoformat().replace("+00:00", "Z") if at else None,
            }

    # Saying.

    def say(self, id_, text):
        self.waits.append((id_, text))
        # While it works, it's read between two steps.
        if not self.working:
            self.begin()

    def begin(self):
        """What waits is said now, as a new turn."""
        self.working = True
        self.error = None
        self.reply = ""
        self.plan_text = None
        if not self.thread:
            if not self.opening:
                self.open()
            return
        if self.waits and self.waits[0][1].strip() == "/compact":
            id_, _ = self.waits.pop(0)
            self.compacting = True
            self.greet(id_)
            self.out(type="user", isReplay=True, uuid=id_, parent_tool_use_id=None, message={"role": "user", "content": "/compact"})
            self.system("status", status="compacting")
            return self.codex.call("thread/compact/start", {"threadId": self.thread}, lambda r, e: self.over(e) if e else None)
        if not self.waits:
            return self.over()
        id_, text = self.waits.pop(0)
        self.steered[id_] = (id_, text)
        model = self.model_now()
        asked = {
            "threadId": self.thread,
            "clientUserMessageId": id_,
            "input": self.input(text),
            "cwd": self.cwd,
            "approvalPolicy": "untrusted",
            "sandboxPolicy": {"type": "dangerFullAccess"},
            "summary": "auto",
            "collaborationMode": {"mode": "plan" if self.mode == "plan" else "default", "settings": {"model": model, "reasoning_effort": self.effort, "developer_instructions": None}},
        }
        if self.model:
            asked["model"] = self.model
        if self.effort:
            asked["effort"] = self.effort

        def started(r, e):
            if e:
                self.steered.pop(id_, None)
                return self.over(e)
            self.turn = self.turn or ((r or {}).get("turn") or {}).get("id")
            self.greet(id_)
            if self.stopping:
                self.interrupt()

        self.codex.call("turn/start", asked, started)

    def greet(self, id_):
        """What's said is with Codex now."""
        self.greeted = True
        self.system("init", permissionMode=self.mode, cwd=self.cwd, model=self.model_now())
        self.system("status", status="requesting", user_message_uuids=[id_])

    def input(self, text):
        files = [f for f in text.split(FILES_MARK, 1)[1].splitlines() if f.startswith("/")] if FILES_MARK in text else []
        return [{"type": "text", "text": text, "text_elements": []}] + [{"type": "localImage", "path": f} for f in files if f.lower().endswith(PICTURES) and os.path.isfile(f)]

    def steer(self):
        """What was said while it works is read before its next step."""
        if not self.turn or self.compacting or self.stopping:
            return
        while self.waits and self.waits[0][1].strip() != "/compact":
            id_, text = self.waits.pop(0)
            one = self.steered[id_] = (id_, text)

            def steered(r, e, one=one):
                # The turn was over by then: it goes with the next one, if it hasn't gone with that yet.
                if e and self.steered.get(one[0]) is one:
                    self.not_read()
                    if self.waits and not self.working:
                        self.begin()

            self.codex.call("turn/steer", {"threadId": self.thread, "expectedTurnId": self.turn, "clientUserMessageId": id_, "input": self.input(text)}, steered)

    def not_read(self):
        """Said while it worked, too late for that: it's still to be read, before what was said after it."""
        self.waits = [(id_, text) for id_, text in self.steered.values() if not (id_ in self.hidden and text.startswith(NO))] + self.waits
        self.steered.clear()

    def open(self):
        """Its thread for this chat: the one it had, if nothing was said without it since, or a new one told of the chat so far."""
        self.opening = True
        kept = state_of(self.id)
        same = {
            "cwd": self.cwd,
            "approvalPolicy": "untrusted",
            "sandbox": "danger-full-access",
            "developerInstructions": self.prompt,
            "config": {"project_doc_fallback_filenames": ["CLAUDE.md"]},
        }
        if self.model:
            same["model"] = self.model

        def opened(r, e):
            thread = ((r or {}).get("thread") or {}).get("id")
            self.began_as = (r or {}).get("model") or ""
            if not thread:
                self.opening = False
                return self.over(e or "Codex didn't begin")
            items = history(self.said.path, self.said.last) if not self.new else []
            if not items:
                return ready(thread)
            self.codex.call("thread/inject_items", {"threadId": thread, "items": items}, lambda r, e: self.failed_to_open(e) if e else ready(thread))

        def resumed(r, e):
            thread = ((r or {}).get("thread") or {}).get("id")
            self.began_as = (r or {}).get("model") or ""
            ready(thread) if thread else self.codex.call("thread/start", same, opened)

        def ready(thread):
            self.thread = thread
            self.opening = False
            self.keep()
            if kept.get("thread") and kept["thread"] != thread:
                # It doesn't know what was said since.
                self.codex.call("thread/delete", {"threadId": kept["thread"]}, lambda r, e: None)
            self.begin() if self.waits else self.over()

        if kept.get("thread") and kept.get("last") == self.said.last:
            self.codex.call("thread/resume", {"threadId": kept["thread"], "excludeTurns": True, **same}, resumed)
        else:
            self.codex.call("thread/start", same, opened)

    def failed_to_open(self, why):
        self.opening = False
        self.over(why)

    def keep(self):
        if not self.thread:
            return
        os.makedirs(KEPT, exist_ok=True)
        with open(state_file(self.id) + ".new", "w") as f:
            json.dump({"thread": self.thread, "last": self.said.last}, f)
        os.replace(state_file(self.id) + ".new", state_file(self.id))

    # Stopping.

    def stop(self):
        if not self.working or self.stopping:
            return
        self.stopping = True
        for id_ in list(self.asks):
            self.drop_ask(id_, "cancel")
        if self.plan_ask:
            self.plan_ask = None
            return self.over()
        self.interrupt()

    def interrupt(self):
        if self.turn:
            self.codex.call("turn/interrupt", {"threadId": self.thread, "turnId": self.turn}, lambda r, e: None)

    # What Codex tells.

    def told_of(self, method, p):
        if p.get("threadId") and self.thread and p["threadId"] != self.thread:
            # An agent of its own: what it changes is there to see if it asks.
            if method == "item/started":
                self.items[(p.get("item") or {}).get("id")] = p.get("item") or {}
            return
        if method == "turn/started":
            self.turn = (p.get("turn") or {}).get("id")
            if self.stopping:
                self.interrupt()
        elif method == "item/started":
            self.started(p.get("item") or {})
        elif method == "item/completed":
            self.completed(p.get("item") or {})
        elif method == "item/agentMessage/delta":
            self.words(p.get("itemId"), "text", p.get("delta") or "")
        elif method == "item/reasoning/summaryTextDelta":
            self.words(p.get("itemId"), "thinking", p.get("delta") or "")
        elif method == "item/reasoning/summaryPartAdded":
            if p.get("itemId") in self.told:
                self.words(p.get("itemId"), "thinking", "\n\n")
        elif method == "turn/plan/updated":
            self.todo(p)
        elif method == "thread/tokenUsage/updated":
            usage = p.get("tokenUsage") or {}
            last = usage.get("last") or {}
            self.used = (last.get("totalTokens") or 0, usage.get("modelContextWindow") or 0)
            self.spent = last
        elif method == "account/rateLimits/updated":
            self.limited(p.get("rateLimits"))
        elif method == "thread/name/updated":
            pass
        elif method == "error":
            error = p.get("error") or {}
            if p.get("willRetry"):
                self.system("api_retry", attempt=1, max_retries=5, error_status=None, error="overloaded" if error.get("codexErrorInfo") in ("serverOverloaded", "internalServerError") else "unknown")
            else:
                self.error = error
        elif method == "turn/completed":
            turn = p.get("turn") or {}
            self.turn = None
            self.over(turn.get("error") if turn.get("status") == "failed" else None, stopped=turn.get("status") == "interrupted")

    def words(self, id_, kind, delta):
        if id_ not in self.told:
            self.told.add(id_)
            self.event(type="message_start", message={"role": "assistant"})
            self.event(type="content_block_start", index=0, content_block={"type": kind})
        self.event(type="content_block_delta", index=0, delta={"type": kind + "_delta", kind: delta})

    def assistant(self, *blocks, keep=True):
        content = list(blocks)
        id_ = str(uuid.uuid4())
        message = {"model": self.model_now(), "id": "msg_" + uuid.uuid4().hex, "type": "message", "role": "assistant", "content": content, "stop_reason": "tool_use" if content[-1]["type"] == "tool_use" else "end_turn", "stop_sequence": None, "usage": self.usage()}
        if keep:
            self.said.line("assistant", message, uuid_=id_)
        self.out(type="assistant", uuid=id_, parent_tool_use_id=None, message=message)

    def usage(self):
        cached = self.spent.get("cachedInputTokens") or 0
        return {"input_tokens": max(0, (self.spent.get("inputTokens") or 0) - cached), "cache_creation_input_tokens": 0, "cache_read_input_tokens": cached, "output_tokens": self.spent.get("outputTokens") or 0}

    def tool(self, id_, name, given):
        self.assistant({"type": "tool_use", "id": id_, "name": name, "input": given})

    def result(self, id_, text, bad=False):
        content = [{"type": "tool_result", "tool_use_id": id_, "content": text, "is_error": bool(bad)}]
        line = self.said.line("user", {"role": "user", "content": content})
        self.out(type="user", uuid=line, parent_tool_use_id=None, message={"role": "user", "content": content})

    def todo(self, p):
        steps = [{"content": s.get("step") or "", "status": {"inProgress": "in_progress"}.get(s.get("status"), s.get("status")), "activeForm": s.get("step") or ""} for s in p.get("plan") or []]
        if steps:
            id_ = "todo_" + uuid.uuid4().hex[:20]
            self.tool(id_, "TodoWrite", {"todos": steps})
            self.result(id_, "ok")

    def steps(self, item):
        """An item of Codex's as Claude Code's tools: [(id, name, input)]."""
        kind, id_ = item.get("type"), re.sub(r"[^a-zA-Z0-9_-]", "_", item.get("id") or uuid.uuid4().hex)
        if kind == "commandExecution":
            return [(id_, *self.command(item))]
        if kind == "fileChange":
            all_ = [e for c in item.get("changes") or [] for e in edits_of(c, self.cwd)]
            return [(f"{id_}_{i}", name, given) for i, (name, given) in enumerate(all_)]
        if kind == "mcpToolCall":
            return [(id_, f"mcp__{item.get('server')}__{item.get('tool')}", item.get("arguments") if isinstance(item.get("arguments"), dict) else {})]
        if kind == "dynamicToolCall":
            return [(id_, item.get("tool") or "tool", item.get("arguments") if isinstance(item.get("arguments"), dict) else {})]
        if kind == "webSearch":
            action = item.get("action") or {}
            if action.get("url"):
                return [(id_, "WebFetch", {"url": action["url"], "prompt": ""})]
            return [(id_, "WebSearch", {"query": item.get("query") or action.get("query") or " · ".join(action.get("queries") or [])})]
        if kind == "imageView":
            return [(id_, "Read", {"file_path": item.get("path") or ""})]
        if kind == "collabAgentToolCall" and item.get("prompt"):
            return [(id_, "Agent", {"description": item["prompt"].strip().splitlines()[0][:80], "prompt": item["prompt"]})]
        return []

    def command(self, item):
        command = unwrapped(item.get("command") or "")
        actions = item.get("commandActions") or []
        if len(actions) == 1 and only_reads(command):
            one = actions[0]
            path = one.get("path")
            if path and not path.startswith("/"):
                path = os.path.normpath(os.path.join(item.get("cwd") or self.cwd, path))
            if one.get("type") == "read" and path:
                return "Read", {"file_path": path}
            if one.get("type") == "search" and one.get("query"):
                return "Grep", {"pattern": one["query"], **({"path": path} if path else {})}
        return "Bash", {"command": command}

    def started(self, item):
        id_, kind = item.get("id"), item.get("type")
        if kind == "userMessage":
            return
        self.items[id_] = item
        if kind == "contextCompaction":
            return self.system("status", status="compacting")
        # What it looks for, or changes, is known only at the end of some.
        if kind in ("commandExecution", "mcpToolCall", "dynamicToolCall", "imageView", "collabAgentToolCall"):
            self.show(item)

    def show(self, item):
        id_ = item.get("id")
        if id_ in self.told:
            return
        self.told.add(id_)
        for step in self.steps(item):
            self.tool(*step)

    def completed(self, item):
        id_, kind = item.get("id"), item.get("type")
        if kind == "userMessage":
            return self.read_by_codex(item)
        self.items[id_] = item
        if kind == "agentMessage":
            text = item.get("text") or ""
            if not text.strip():
                return
            self.reply = text
            if id_ not in self.told:
                self.words(id_, "text", text)
            return self.assistant({"type": "text", "text": text})
        if kind == "plan":
            self.plan_text = item.get("text") or ""
            self.reply = self.plan_text
            return
        if kind == "reasoning":
            return
        if kind == "contextCompaction":
            self.system("status", status=None)
            self.system("compact_boundary", compact_metadata={"trigger": "manual" if self.compacting else "auto"})
            return
        if kind == "imageGeneration":
            path = item.get("savedPath")
            if path:
                return self.assistant({"type": "text", "text": f"![{(item.get('revisedPrompt') or 'picture')[:80].replace(chr(10), ' ').replace(']', '')}]({path})"})
            return
        steps = self.steps(item)
        if not steps:
            return
        if id_ in self.done:
            return
        self.done.add(id_)
        self.show(item)
        text, bad = self.came(item)
        if item.get("status") == "declined" and self.deny_words:
            text = "\n".join(self.deny_words)
        for step in steps:
            self.result(step[0], text, bad)
        self.keep()
        if self.deny_words:
            id_ = str(uuid.uuid4())
            self.hidden.add(id_)
            self.waits.insert(0, (id_, "\n".join(self.deny_words)))
            self.deny_words = []
        self.steer()

    def came(self, item):
        kind, status = item.get("type"), item.get("status")
        if status == "declined":
            return "The user doesn't want to proceed with this tool use. The tool use was rejected.", True
        if kind == "commandExecution":
            code, text = item.get("exitCode"), item.get("aggregatedOutput") or ""
            bad = code not in (0, None) or status == "failed"
            return (f"Exit code {code}\n{text}" if bad and code is not None else text), bad
        if kind == "mcpToolCall":
            error = item.get("error")
            return (error.get("message") or "", True) if error else (result_text((item.get("result") or {}).get("content")), status == "failed")
        if kind == "dynamicToolCall":
            return result_text(item.get("contentItems")), item.get("success") is False
        if kind == "webSearch":
            return "\n".join(f"{r.get('title') or ''} {r.get('url') or ''}".strip() for r in item.get("results") or [] if isinstance(r, dict)), False
        return "", status == "failed"

    def read_by_codex(self, item):
        id_ = item.get("clientId")
        if id_ not in self.steered:
            return
        _, text = self.steered.pop(id_)
        if id_ in self.hidden:
            return self.hidden.discard(id_)
        content = {"role": "user", "content": text}
        self.said.line("user", content, uuid_=id_, permissionMode=self.mode)
        if self.new:
            self.new = False
        self.keep()
        self.out(type="user", isReplay=True, uuid=id_, parent_tool_use_id=None, message=content)

    # What Codex asks.

    def asked_by(self, o):
        method, p, id_ = o["method"], o.get("params") or {}, o["id"]

        def reply(**result):
            self.codex.send({"id": id_, "result": result})

        if self.stopping and method.startswith("item/") and method.endswith("equestApproval") and "permissions" not in method:
            return reply(decision="cancel")
        if method == "item/commandExecution/requestApproval":
            command = unwrapped(p.get("command") or (self.items.get(p.get("itemId")) or {}).get("command") or "")
            if command and not p.get("networkApprovalContext") and not p.get("additionalPermissions") and only_reads(command):
                return reply(decision="accept")
            given = {"command": command or compact({k: v for k, v in p.items() if v and k not in ("threadId", "turnId", "itemId", "startedAtMs")})}
            if p.get("reason"):
                given["description"] = p["reason"]
            return self.ask(id_, method, p, "Bash", given, [{"type": "addRules", "behavior": "allow", "destination": "session", "rules": [{"toolName": "Bash", "ruleContent": command}]}] if command else [])
        if method == "item/fileChange/requestApproval":
            item = self.items.get(p.get("itemId")) or {}
            edits = [e for c in item.get("changes") or [] for e in edits_of(c, self.cwd)]
            if self.mode == "acceptEdits" and edits and not p.get("grantRoot") and all(self.within(c) for c in item["changes"]):
                return reply(decision="accept")
            if len(edits) == 1:
                name, given = edits[0]
            else:
                name, given = "Edits", {e[1].get("file_path") or f"{i + 1}": toned(*e) for i, e in enumerate(edits)} if len({e[1].get("file_path") for e in edits}) == len(edits) else {"files": [f"{e[1].get('file_path') or ''}\n{toned(*e)}".strip() for e in edits]}
            # Nothing is agreed to unseen.
            if not edits:
                return reply(decision="decline")
            return self.ask(id_, method, p, name, given, [])
        if method == "item/tool/requestUserInput":
            questions = [{"question": q.get("question") or q.get("header") or "", "header": q.get("header") or "", "multiSelect": False, "options": [{"label": x.get("label") or "", "description": x.get("description") or ""} for x in q.get("options") or []]} for q in p.get("questions") or []]
            return self.ask(id_, method, p, "AskUserQuestion", {"questions": questions}, [])
        if method == "item/permissions/requestApproval":
            return self.ask(id_, method, p, "Permissions", {"reason": p.get("reason") or "", "permissions": p.get("permissions") or {}}, [])
        if method == "mcpServer/elicitation/request":
            return reply(action="decline", content=None)
        self.codex.send({"id": id_, "error": {"code": -32601, "message": "not supported"}})

    def within(self, change):
        paths = [change.get("path") or "", (change.get("kind") or {}).get("move_path") if isinstance(change.get("kind"), dict) else None]
        root = os.path.realpath(self.cwd)
        for path in paths:
            if path is None:
                continue
            real = os.path.realpath(os.path.join(root, path))
            if not real.startswith(root.rstrip("/") + "/") or SECRETS.search(real) or re.search(r"/\.(git|codex|claude|config|bash|zsh|profile|local/bin)", real[len(root) :]):
                return False
        return True

    def ask(self, id_, method, p, name, given, suggestions):
        self.asked += 1
        ours = f"codex{self.asked}"
        self.asks[ours] = (id_, method, p)
        self.out(type="control_request", request_id=ours, request={"subtype": "can_use_tool", "tool_name": name, "input": given, "permission_suggestions": suggestions})

    def drop_ask(self, ours, decision):
        id_, method, p = self.asks.pop(ours)
        self.codex.send({"id": id_, "result": self.decided(method, p, decision, {})})
        self.out(type="control_cancel_request", request_id=ours)

    def decided(self, method, p, decision, given):
        if method == "item/tool/requestUserInput":
            said = given.get("answers") or {}
            return {"answers": {q["id"]: {"answers": [said[q.get("question") or q.get("header") or ""]]} for q in p.get("questions") or [] if (q.get("question") or q.get("header") or "") in said}}
        if method == "item/permissions/requestApproval":
            return {"permissions": p.get("permissions") or {} if decision.startswith("accept") else {}, "scope": "turn"}
        return {"decision": decision}

    def answer(self, ours, r):
        yes = r.get("behavior") == "allow"
        words = (r.get("message") or "").strip()
        if ours == self.plan_ask:
            return self.planned(yes, r, words)
        if ours not in self.asks:
            return
        id_, method, p = self.asks.pop(ours)
        for change in r.get("updatedPermissions") or []:
            if change.get("type") == "setMode":
                self.mode = change.get("mode") if change.get("mode") in MODES else self.mode
        always = any(c.get("type") == "addRules" for c in r.get("updatedPermissions") or [])
        # Why, Codex knows only from words said after.
        if not yes and words and method != "item/tool/requestUserInput":
            self.deny_words.append(words)
        self.codex.send({"id": id_, "result": self.decided(method, p, ("acceptForSession" if always else "accept") if yes else "decline", r.get("updatedInput") or {})})

    # A turn's end.

    def over(self, error=None, stopped=False):
        stopped = stopped or bool(self.stopping)
        self.stopping = None
        self.not_read()
        self.compacting, was_compacting = False, self.compacting
        for id_ in list(self.asks):
            self.drop_ask(id_, "cancel")
        if stopped:
            if self.thread:
                # Codex leaves the command at work otherwise.
                self.codex.call("thread/backgroundTerminals/clean", {"threadId": self.thread}, lambda r, e: None)
            self.unfinished("The user stopped it.")
            if self.plan_text:
                self.assistant({"type": "text", "text": self.plan_text})
                self.plan_text = None
            if self.greeted:
                self.said.line("user", {"role": "user", "content": [{"type": "text", "text": STOPPED}]})
            self.keep()
            self.working = False
            self.out(type="result", subtype="error_during_execution", is_error=True, result="", errors=[])
            if self.waits:
                self.begin()
            return
        error = error or self.error
        self.error = None
        if error:
            self.unfinished("It broke off.")
            self.working = False
            self.broke(error)
            return self.keep()
        if self.mode == "plan" and self.plan_text and not was_compacting:
            return self.offer()
        self.unfinished("")
        self.keep()
        # Said as it ended: one answer follows the other.
        if self.waits and not was_compacting:
            return self.begin()
        self.working = False
        self.out(type="result", subtype="success", is_error=False, result=self.reply)
        if self.waits:
            self.begin()

    def unfinished(self, why):
        """Each step in what's written down has its result, or Claude can't go on from there."""
        for item in list(self.items.values()):
            if item.get("status") == "inProgress" and item.get("id") in self.told:
                self.done.add(item["id"])
                for step in self.steps(item):
                    self.result(step[0], why or item.get("aggregatedOutput") or "", bool(why))
        self.items.clear()
        self.told.clear()

    def broke(self, error):
        if isinstance(error, str):
            error = {"message": error}
        info = error.get("codexErrorInfo")
        kind = info if isinstance(info, str) else next(iter(info)) if info else ""
        why = (error.get("message") or kind or "Codex gave no answer").strip()
        status = (info.get(kind) or {}).get("httpStatusCode") if isinstance(info, dict) else None

        def says(text, **more):
            message = {"model": "<synthetic>", "id": str(uuid.uuid4()), "type": "message", "role": "assistant", "content": [{"type": "text", "text": text}], "stop_reason": "stop_sequence", "stop_sequence": "", "usage": {"input_tokens": 0, "output_tokens": 0}}
            id_ = self.said.line("assistant", message, isApiErrorMessage=True, **more) if self.greeted else str(uuid.uuid4())
            self.out(type="assistant", uuid=id_, parent_tool_use_id=None, is_api_error_message=True, message=message, **more)

        # Of those who answer for nothing up to a point; the words say until when, as nothing else keeps it.
        if error.get("freeUntil"):
            at = error["freeUntil"]
            self.out(type="rate_limit_event", rate_limit_info={"status": "rejected", "resetsAt": at, "rateLimitType": "free"})
            text = "You've hit your free limit · resets " + datetime.datetime.fromtimestamp(at, datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
            says(text, error="rate_limit")
        elif kind in ("usageLimitExceeded", "sessionBudgetExceeded"):
            full = max(self.limits.items(), key=lambda l: l[1]["utilization"], default=(None, {}))
            at = full[1].get("resets_at")
            at = int(datetime.datetime.fromisoformat(at.replace("Z", "+00:00")).timestamp()) if at else 0
            self.out(type="rate_limit_event", rate_limit_info={"status": "rejected", "resetsAt": at, "rateLimitType": full[0] or ""})
            text = "You've hit your Codex limit"
            says(text, error="rate_limit")
        else:
            if kind == "unauthorized" or status == 401 or "codex login" in why:
                text = "Codex: not logged in · run codex login"
            elif kind in ("httpConnectionFailed", "responseStreamConnectionFailed", "responseStreamDisconnected", "responseTooManyFailedAttempts") and not (status and status >= 400):
                text = "API Error: Connection error: " + why
            elif kind in ("serverOverloaded", "internalServerError") or status and status >= 500:
                text = "API Error: 529 Overloaded: " + why
            elif kind == "contextWindowExceeded":
                text = "Prompt is too long"
            else:
                text = why
            says(text)
        self.out(type="result", subtype="error_during_execution", is_error=True, result=text, errors=[text])

    # A plan, agreed to or not, as Claude Code has it.

    def offer(self):
        self.asked += 1
        self.plan_ask = f"codex{self.asked}"
        self.out(type="control_request", request_id=self.plan_ask, request={"subtype": "can_use_tool", "tool_name": "ExitPlanMode", "input": {"plan": self.plan_text}, "permission_suggestions": []})

    def planned(self, yes, r, words):
        self.plan_ask = None
        step = "plan_" + uuid.uuid4().hex[:20]
        self.tool(step, "ExitPlanMode", {"plan": self.plan_text})
        self.result(step, "User has approved your plan. You can now start coding." if yes else words or "The user doesn't want it now.", not yes)
        self.unfinished("")
        id_ = str(uuid.uuid4())
        if yes:
            self.mode = next((c.get("mode") for c in r.get("updatedPermissions") or [] if c.get("type") == "setMode" and c.get("mode") in MODES), "default")
            self.system("status", permissionMode=self.mode, status=None)
            self.waits.insert(0, (id_, "The user agrees to the plan. Carry it out."))
        else:
            self.waits.insert(0, (id_, words or "The user said no to the plan. Ask what to change."))
        self.hidden.add(id_)
        self.begin()


def toned(name, given):
    if name == "Write":
        return "\n".join("+ " + line for line in given["content"].splitlines())
    if name == "Edit":
        return "\n".join(["- " + line for line in given["old_string"].splitlines()] + ["+ " + line for line in given["new_string"].splitlines()])
    return given.get("command") or compact(given)


def about():
    """What a chat with it would say at its start."""
    chat = Chat({"cwd": HOME})
    left = {"model/list", "limits"}
    chat.codex.calls.clear()
    chat.codex.call("model/list", {}, lambda r, e: (chat.got_models(r, e), left.discard("model/list")))
    chat.codex.call("account/rateLimits/read", {}, lambda r, e: (chat.limited((r or {}).get("rateLimits")), left.discard("limits")))
    while left:
        where, o = chat.q.get(timeout=30)
        if where == "gone":
            sys.exit("\n".join(chat.codex.complaints[-4:]) or 1)
        if where == "codex" and "method" not in o:
            chat.codex.answered(o)
    chat.codex.p.terminate()
    print(compact({"models": chat.models, "rate_limits": chat.limits}))


def delete(chat):
    thread = state_of(chat).get("thread")
    if os.path.isfile(state_file(chat)):
        os.remove(state_file(chat))
    if not thread:
        return
    to = queue.Queue()
    codex = Server(to)
    over = []
    codex.call("thread/delete", {"threadId": thread}, lambda r, e: over.append(e))
    while not over:
        where, o = to.get(timeout=30)
        if where == "gone":
            break
        if where == "codex" and "method" not in o:
            codex.answered(o)
    codex.p.terminate()


if __name__ == "__main__":
    if sys.argv[1:2] == ["run"]:
        Chat(json.loads(sys.argv[2])).run()
    elif sys.argv[1:2] == ["about"]:
        about()
    elif sys.argv[1:2] == ["delete"] and re.fullmatch(r"[0-9a-f-]{36}", sys.argv[2]):
        delete(sys.argv[2])
    else:
        sys.exit(__doc__)
