#!/usr/bin/env python3
"""Fork: a chat with any agent that speaks ACP, the Agent Client Protocol, spoken as Claude Code speaks it.

What Codex's bridge (codex-chat.py, next to this) does for Codex, with all that's the same taken from there: how the chat is
written down, what it's told of, what's asked of the user. Here is what's said to the agent, and what it tells.

  acp-chat.py run <agent> '{"id":…,"cwd":…,"mode":…,"model":…,"prompt":…}'
  acp-chat.py about <agent>              its models
  acp-chat.py delete <agent> <chat id>

An agent is here once it was tried: it has to ask before it does anything, or the chat's "asks" means nothing.
app/src/shots/python/acp-chat-test.py tries all of it on a made-up one.
"""

import base64
import difflib
import importlib.util
import json
import mimetypes
import os
import queue
import re
import subprocess
import sys
import tempfile
import threading
import time
import uuid

sys.dont_write_bytecode = True
_spec = importlib.util.spec_from_file_location("codex_chat", os.path.join(os.path.dirname(os.path.realpath(__file__)), "codex-chat.py"))
base = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(base)

# All it does is asked of the chat, which lets through what only reads. Its own copies of the folder before each turn take
# minutes in a large one, and the launcher has its own. What it asks the user it's to ask in words.
OPENCODE = {"permission": {"*": "ask", "todowrite": "allow", "question": "deny"}, "snapshot": False, "autoupdate": False}

AGENTS = {
    "opencode": {
        "title": "OpenCode",
        "command": ["opencode", "acp"],
        # The user's rules and skills for Claude are personal, and its free models belong to others.
        # Nor does it look after files: under proot that takes half a processor for as long as the chat is there, saying nothing.
        "env": {"OPENCODE_DISABLE_CLAUDE_CODE": "1", "OPENCODE_DISABLE_FILEWATCHER": "1", "OPENCODE_FILEWATCHER_DISABLE": "1", "OPENCODE_DISABLE_AUTOUPDATE": "1", "OPENCODE_CONFIG_CONTENT": base.compact(OPENCODE)},
        # The first of them that's there, unless the user has a model of their own. These keep nothing of what's said (opencode.ai/docs/zen, December 2026).
        "prefer": ["opencode/deepseek-v4.1-flash-free", "opencode/hy4-flash-free"],
        "learns": lambda model: model == "opencode/big-pickle" or model.startswith("opencode/") and model.endswith("-free"),
    },
}

# Said by the launcher in its own words (ChatModel.learns).
LEARNS = "free, learns"
KEEPS_NOT = "free, keeps nothing"

NOT_LOGGED_IN = -32000


class Server(base.Server):
    """The agent: calls answered by [then], and the rest into the queue."""

    def __init__(self, agent, cwd, to):
        command = [os.environ["ACP_CHAT_PROGRAM"]] if os.environ.get("ACP_CHAT_PROGRAM") else agent["command"]
        self.p = subprocess.Popen(command, cwd=cwd, env={**os.environ, **agent.get("env", {})}, stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True, encoding="utf-8", errors="replace")
        self.calls, self.n, self.to, self.complaints = {}, 0, to, []
        threading.Thread(target=self.read, daemon=True).start()
        threading.Thread(target=self.complain, daemon=True).start()

    def send(self, o):
        super().send({"jsonrpc": "2.0", **o})

    def call(self, method, params=None, then=None):
        # What's asked of Codex alone.
        if not method.startswith("thread/"):
            super().call(method, params, then)

    def answered(self, o):
        then = self.calls.pop(o.get("id"), None)
        if then:
            then(o.get("result"), o.get("error"))


def options_of(session):
    """What can be chosen in a session, by what it is: {"model": (id, value now, [(value, name, about)]), "mode": …}; id None: by a call of its own."""
    all_ = {}
    for o in session.get("configOptions") or []:
        kind = o.get("category") or o.get("id")
        if kind not in ("model", "mode") or o.get("type", "select") != "select":
            continue
        flat = [x for y in o.get("options") or [] for x in (y.get("options") if isinstance(y.get("options"), list) else [y])]
        all_[kind] = (o.get("id"), o.get("currentValue"), [(x.get("value"), x.get("name") or x.get("value"), x.get("description") or "") for x in flat if x.get("value")])
    models, modes = session.get("models") or {}, session.get("modes") or {}
    if "model" not in all_ and models.get("availableModels"):
        all_["model"] = (None, models.get("currentModelId"), [(m.get("modelId"), m.get("name") or m.get("modelId"), m.get("description") or "") for m in models["availableModels"]])
    if "mode" not in all_ and modes.get("availableModes"):
        all_["mode"] = (None, modes.get("currentModeId"), [(m.get("id"), m.get("name") or m.get("id"), m.get("description") or "") for m in modes["availableModes"]])
    return all_


class Chat(base.Chat):
    def __init__(self, name, given):
        self.agent, self.name = AGENTS[name], name
        self.can = {}
        self.choices = {}
        self.own = None  # its model, if nobody chooses another
        self.allowed = set()  # for as long as this runs
        self.block = None  # what's being said: (id, kind, [words])
        self.tells = False  # of what was said before: none of that is new
        self.primed = False
        self.turns = 0
        self.why_not = None
        self.works = None  # the mode it does things in
        keeps(name)
        server = base.Server
        # [base.Chat] begins it, and asks Codex for what this has in its own way.
        base.Server = lambda to: Silent()
        try:
            super().__init__(given)
        finally:
            base.Server = server
        self.codex = Server(self.agent, self.cwd, self.q)
        self.open()

    # Its session.

    def open(self):
        """The session it had for this chat, if nothing was said without it since, or a new one told of the chat so far."""
        self.opening = True
        self.why_not = None
        kept = base.state_of(self.id) if not self.new else {}
        here = {"cwd": self.cwd, "mcpServers": []}

        def met(r, e):
            if e:
                return self.failed_to_open(e)
            self.can = (r or {}).get("agentCapabilities") or {}
            again = "session/resume" if "resume" in (self.can.get("sessionCapabilities") or {}) else "session/load" if self.can.get("loadSession") else None
            if again and kept.get("thread") and kept.get("last") == self.said.last:
                self.tells = again == "session/load"
                return self.codex.call(again, {"sessionId": kept["thread"], **here}, lambda r, e: begin() if e else ready(kept["thread"], r or {}, True))
            begin()

        def begin():
            self.codex.call("session/new", here, lambda r, e: self.failed_to_open(e or {"message": self.agent["title"] + " didn't begin"}) if e or not (r or {}).get("sessionId") else ready(r["sessionId"], r, False))

        def ready(session, r, again):
            self.tells = False
            self.primed = again
            self.thread = session
            self.opening = False
            self.chosen(options_of(r))
            _, now, modes = self.choices.get("mode") or (None, None, [])
            self.works = now if now != self.plans() else next((v for v, _, _ in modes if v != now), None)
            if self.waits or self.working:
                self.begin()

        if self.can:
            return begin()
        self.codex.call("initialize", {"protocolVersion": 1, "clientCapabilities": {"fs": {"readTextFile": False, "writeTextFile": False}, "terminal": False}, "clientInfo": {"name": "omalauncher_chat", "title": "Omalauncher", "version": "1"}}, met)

    def failed_to_open(self, why):
        self.tells = False
        self.opening = False
        self.why_not = why
        self.no_models()
        if self.working or self.waits:
            self.working = True
            self.greeted = True
            for id_, text in self.waits:
                self.heard_by(id_, text)
            self.waits.clear()
            self.over(why)

    def no_models(self):
        self.models = self.models or []
        for then in self.models_wait:
            then()
        self.models_wait.clear()

    def chosen(self, choices):
        self.choices.update(choices)
        if "model" not in self.choices or self.models:
            return self.no_models()
        _, now, all_ = self.choices["model"]
        there = [value for value, _, _ in all_]
        learns = self.agent.get("learns") or (lambda model: False)
        self.own = now
        if learns(now or ""):
            self.own = next((m for m in self.agent.get("prefer") or [] if m in there), now)

        def about(value, said):
            return KEEPS_NOT if value in (self.agent.get("prefer") or []) else LEARNS if learns(value) else said

        def called(value, name):
            # "OpenCode / Big Pickle": whose it is, when there are several.
            if " / " in name and len({n.split(" / ", 1)[0] for _, n, _ in all_}) == 1:
                name = name.split(" / ", 1)[1]
            # Said under it anyway, unless there's another that's paid for.
            short = name.removesuffix(" Free")
            return name if any(n.endswith(short) for _, n, _ in all_) else short

        self.models = [{"value": value, "displayName": called(value, name), "description": about(value, said), "supportedEffortLevels": []} for value, name, said in all_]
        mine = next((m for m in self.models if m["value"] == self.own), None)
        if mine:
            self.models.insert(0, {"value": "default", "displayName": "Default", "description": mine["displayName"] + " · " + mine["description"], "supportedEffortLevels": [], "of": self.own})
        self.no_models()

    def model_now(self):
        return self.model or self.own or ""

    def choose(self, kind, value):
        id_, now, all_ = self.choices.get(kind) or (None, None, [])
        if not value or value == now or value not in [v for v, _, _ in all_]:
            return
        self.choices[kind] = (id_, value, all_)

        def done(r, e):
            if e and self.choices[kind][1] == value:
                self.choices[kind] = (id_, now, all_)

        if id_:
            self.codex.call("session/set_config_option", {"sessionId": self.thread, "configId": id_, "value": value}, done)
        else:
            self.codex.call("session/set_" + kind, {"sessionId": self.thread, kind + "Id": value}, done)

    def plans(self):
        return next((v for v, name, _ in (self.choices.get("mode") or (None, None, []))[2] if "plan" in (v.lower(), name.lower())), None)

    # Saying.

    def begin(self):
        """What waits is said now, as a new turn."""
        self.working = True
        self.error = None
        self.reply = ""
        if not self.thread:
            if not self.opening:
                self.open()
            return
        if self.stopping or not self.waits:
            return self.over()
        self.choose("model", self.model_now())
        self.choose("mode", self.plans() if self.mode == "plan" else self.works)
        id_, text = self.waits.pop(0)
        self.compacting = text.strip() == "/compact"
        self.greet(id_)
        if self.compacting:
            self.out(type="user", isReplay=True, uuid=id_, parent_tool_use_id=None, message={"role": "user", "content": "/compact"})
            self.system("status", status="compacting")
        prompt = self.input(text) if self.compacting or self.primed else self.input(self.first(text), text)
        self.primed = self.primed or not self.compacting
        # Before it's written down: the chat so far is what went before it.
        if not self.compacting:
            self.heard_by(id_, text)
        self.turns += 1
        turn = self.turn = self.turns

        def done(r, e):
            if self.turn != turn:
                return
            self.turn = None
            self.used_up((r or {}).get("usage") or {})
            self.flush()
            if self.compacting and not e:
                self.system("status", status=None)
                self.system("compact_boundary", compact_metadata={"trigger": "manual"})
            if not e and (r or {}).get("stopReason") == "refusal" and not self.reply:
                e = {"message": self.agent["title"] + " refused to answer this"}
            self.over(e)

        self.codex.call("session/prompt", {"sessionId": self.thread, "prompt": prompt}, done)

    def heard_by(self, id_, text):
        """It's with the agent: one that speaks ACP says nothing of having read it."""
        if id_ in self.hidden:
            return self.hidden.discard(id_)
        content = {"role": "user", "content": text}
        self.said.line("user", content, uuid_=id_, permissionMode=self.mode)
        self.new = False
        self.keep()
        self.out(type="user", isReplay=True, uuid=id_, parent_tool_use_id=None, message=content)

    def first(self, text):
        """ACP has no place for what the launcher says of itself, nor for a chat that went on without the agent."""
        told = [f"<launcher>\nNot the user's words: how it is here.\n{self.prompt}\n</launcher>"] if self.prompt else []
        before = base.history(self.said.path, self.said.last) if not self.new else []
        if before:
            told.append("<chat_so_far>\n" + "\n\n".join(("You" if i["role"] == "assistant" else "The user") + ":\n" + i["content"][0]["text"] for i in before) + "\n</chat_so_far>")
        return "\n\n".join(told + [text])

    def input(self, text, own=None):
        own = text if own is None else own
        blocks = [{"type": "text", "text": text}]
        files = [f for f in own.split(base.FILES_MARK, 1)[1].splitlines() if f.startswith("/")] if base.FILES_MARK in own else []
        if (self.can.get("promptCapabilities") or {}).get("image"):
            for f in files:
                if f.lower().endswith(base.PICTURES) and os.path.isfile(f) and os.path.getsize(f) < 5_000_000:
                    with open(f, "rb") as data:
                        blocks.append({"type": "image", "mimeType": mimetypes.guess_type(f)[0] or "image/png", "data": base64.b64encode(data.read()).decode()})
        return blocks

    def steer(self):
        """What's said while it works waits for the end: not each can be told of it before."""

    def interrupt(self):
        if self.turn:
            self.codex.send({"method": "session/cancel", "params": {"sessionId": self.thread}})

    # What it tells.

    def told_of(self, method, p):
        # An agent of its own is in another session.
        if method != "session/update" or self.tells or p.get("sessionId") != self.thread:
            return
        u = p.get("update") or {}
        kind = u.get("sessionUpdate")
        if kind in ("agent_message_chunk", "agent_thought_chunk"):
            content = u.get("content") or {}
            if content.get("type") == "text" and content.get("text") and self.turn and not self.compacting:
                self.chunk("text" if kind == "agent_message_chunk" else "thinking", u.get("messageId"), content["text"])
        elif kind in ("tool_call", "tool_call_update"):
            self.step(u)
        elif kind == "plan":
            self.flush()
            self.todo({"plan": [{"step": e.get("content"), "status": e.get("status")} for e in u.get("entries") or []]})
        elif kind == "usage_update":
            self.used = (u.get("used") or 0, u.get("size") or 0)
        elif kind == "config_option_update":
            self.choices.update(options_of(u))
        elif kind == "current_mode_update" and "mode" in self.choices:
            id_, _, all_ = self.choices["mode"]
            self.choices["mode"] = (id_, u.get("currentModeId"), all_)

    def chunk(self, kind, of, words):
        if self.block and (self.block[1] != kind or of and self.block[3] and of != self.block[3]):
            self.flush()
        if not self.block:
            self.block = (uuid.uuid4().hex, kind, [], of)
        self.block[2].append(words)
        self.words(self.block[0], kind, words)

    def flush(self):
        """What was being said is whole."""
        block, self.block = self.block, None
        if not block or block[1] != "text":
            return
        text = "".join(block[2]).strip()
        if text:
            self.reply = text
            self.assistant({"type": "text", "text": text})

    def used_up(self, usage):
        # How full the chat is is read from what's written down: that's what it knows last.
        if self.used:
            out = min(usage.get("outputTokens") or 0, self.used[0])
            self.spent = {"cachedInputTokens": self.used[0] - out, "inputTokens": self.used[0] - out, "outputTokens": out}

    def step(self, u):
        id_ = u.get("toolCallId")
        if not id_:
            return
        self.flush()
        item = self.items.setdefault(id_, {"id": id_, "type": "acp", "status": "inProgress"})
        for key, value in u.items():
            if value not in (None, [], {}) and key != "sessionUpdate":
                item["is" if key == "status" else key] = value
        if item.get("is") in ("completed", "failed"):
            return self.completed(item)
        # Until then what it's given is still on its way.
        if item.get("is") == "in_progress" and (item.get("kind") != "edit" or self.edits(item)):
            self.show(item)

    def completed(self, item):
        id_ = item["id"]
        if id_ in self.done:
            return
        self.done.add(id_)
        item["status"] = "completed"
        self.show(item)
        text, bad = self.came(item)
        declined = item.get("declined")
        if declined and self.deny_words:
            text = "\n".join(self.deny_words)
        for step in self.steps(item):
            self.result(step[0], text, bad or bool(declined))
        self.keep()
        if declined and self.deny_words:
            said = str(uuid.uuid4())
            self.hidden.add(said)
            self.waits.insert(0, (said, "The user said no to that, with these words: " + "\n".join(self.deny_words)))
            self.deny_words = []

    def came(self, item):
        if item.get("declined"):
            return "The user doesn't want to proceed with this tool use. The tool use was rejected.", True
        text = "\n".join(base.result_text([c.get("content")]) for c in item.get("content") or [] if c.get("type") == "content" and c.get("content"))
        raw = item.get("rawOutput") if isinstance(item.get("rawOutput"), dict) else {}
        meta = raw.get("metadata") if isinstance(raw.get("metadata"), dict) else {}
        code = next((c for c in (meta.get("exit"), raw.get("exitCode"), raw.get("exit_code")) if isinstance(c, int)), None)
        bad = item.get("is") == "failed" or code not in (0, None)
        return (f"Exit code {code}\n{text}" if code else text), bad

    def edits(self, item):
        """Its changes to files as Claude Code has them: from what it shows of them, or what it's to put in place of what."""
        all_ = []
        for c in item.get("content") or []:
            if c.get("type") != "diff":
                continue
            path = self.whole(c.get("path") or "")
            old, new = c.get("oldText"), c.get("newText") or ""
            if not old:
                all_.append(("Write", {"file_path": path, "content": new}))
            elif old != new:
                diff = "\n".join(line.rstrip("\n") for line in difflib.unified_diff(old.splitlines(), new.splitlines(), lineterm="", n=2))
                all_ += base.edits_of({"path": path, "kind": "update", "diff": diff}, self.cwd)
        if all_:
            return all_
        raw = item.get("rawInput") if isinstance(item.get("rawInput"), dict) else {}
        path = raw.get("path") or raw.get("file_path") or raw.get("filePath")
        old, new = raw.get("oldString", raw.get("old_string")), raw.get("newString", raw.get("new_string"))
        if path and old is not None and new is not None:
            return [("Edit", {"file_path": self.whole(path), "old_string": old, "new_string": new})]
        if path and isinstance(raw.get("content"), str):
            return [("Write", {"file_path": self.whole(path), "content": raw["content"]})]
        return []

    def whole(self, path):
        return path if path.startswith("/") else os.path.normpath(os.path.join(self.cwd, path))

    def steps(self, item):
        id_ = re.sub(r"[^a-zA-Z0-9_-]", "_", item["id"])
        raw = item.get("rawInput") if isinstance(item.get("rawInput"), dict) else {}
        kind, title = item.get("kind"), item.get("title") or item.get("name") or "tool"
        path = next((l.get("path") for l in item.get("locations") or [] if l.get("path")), None) or raw.get("path") or raw.get("file_path")
        if kind == "execute":
            command = raw.get("command") or title
            command = " ".join(map(base.shell, command)) if isinstance(command, list) else command
            return [(id_, "Bash", {"command": command, **({"description": raw["description"]} if raw.get("description") else {})})]
        edits = self.edits(item)
        if edits:
            # What's shown of it has been written down: it doesn't change under it.
            item.setdefault("edits", edits)
            return [(f"{id_}_{i}", name, given) for i, (name, given) in enumerate(item["edits"])]
        if kind == "read" and path:
            return [(id_, "Read", {"file_path": self.whole(path)})]
        if kind == "search":
            return [(id_, "Grep", {"pattern": raw.get("pattern") or raw.get("query") or title, **({"path": self.whole(path)} if path else {})})]
        if kind == "fetch":
            return [(id_, "WebFetch", {"url": raw["url"], "prompt": ""}) if raw.get("url") else (id_, "WebSearch", {"query": raw.get("query") or title})]
        if kind == "delete" and path:
            return [(id_, "Bash", {"command": "rm " + base.shell(self.whole(path))})]
        return [(id_, item.get("name") or title, raw)]

    # What it asks.

    def asked_by(self, o):
        method, p, id_ = o["method"], o.get("params") or {}, o["id"]
        if method != "session/request_permission":
            return self.codex.send({"id": id_, "error": {"code": -32601, "message": "not supported"}})

        def reply(decision):
            self.codex.send({"id": id_, "result": self.decided(method, p, decision, {})})

        if self.stopping or not self.turn:
            return reply("cancel")
        told = p.get("toolCall") or {}
        ours = p.get("sessionId") == self.thread
        item = dict(self.items.get(told.get("toolCallId")) or {"id": told.get("toolCallId") or uuid.uuid4().hex, "type": "acp"}) if ours else {"id": told.get("toolCallId") or uuid.uuid4().hex, "type": "acp"}
        item.pop("edits", None)
        item.update({k: v for k, v in told.items() if v not in (None, [], {}) and k != "status"})
        steps = [(name, given) for _, name, given in self.steps(item)]
        if self.harmless(item, steps):
            return reply("accept")
        kind = item.get("kind")
        if self.mode == "plan":
            # It's to look, not to do.
            self.refused(told.get("toolCallId"))
            return reply("decline")
        edits = [given for name, given in steps if name in ("Edit", "Write")]
        if edits and len(edits) == len(steps) and self.mode == "acceptEdits" and all(self.within({"path": e["file_path"]}) for e in edits):
            return reply("accept")
        if kind == "edit" and not edits:
            # Nothing is agreed to unseen.
            self.refused(told.get("toolCallId"))
            return reply("decline")
        if len(steps) == 1:
            name, given = steps[0]
        else:
            name, given = "Edits", {"files": [f"{g.get('file_path') or ''}\n{base.toned(n, g)}".strip() for n, g in steps]}
        command = given.get("command") if name == "Bash" else None
        if command and command in self.allowed:
            return reply("accept")
        if name not in ("Bash", "Edits") and not given:
            given = {"what": item.get("title") or name}
        self.ask(id_, method, {**p, "command": command}, name, given, [{"type": "addRules", "behavior": "allow", "destination": "session", "rules": [{"toolName": "Bash", "ruleContent": command}]}] if command else [])

    def harmless(self, item, steps):
        """Only looks, and not at what's secret."""
        for name, given in steps:
            if name == "Bash":
                if not base.only_reads(given.get("command") or ""):
                    return False
            elif name in ("Read", "Grep") and item.get("kind") in ("read", "search"):
                seen = [l.get("path") or "" for l in item.get("locations") or []] + [given.get("file_path") or "", given.get("path") or ""]
                if any(base.SECRETS.search(one) or base.SECRETS.search(os.path.realpath(one)) for one in seen if one):
                    return False
            else:
                return False
        return bool(steps)

    def refused(self, call):
        if call in self.items:
            self.items[call]["declined"] = True

    def decided(self, method, p, decision, given):
        if decision == "acceptForSession" and p.get("command"):
            self.allowed.add(p["command"])
        # Always is for this chat alone, and this remembers it: the agent would for all that's to come.
        want = ("allow_once", "allow_always") if decision.startswith("accept") else ("reject_once", "reject_always") if decision == "decline" else ()
        options = p.get("options") or []
        pick = next((o for k in want for o in options if o.get("kind") == k), None)
        if decision == "decline":
            self.refused((p.get("toolCall") or {}).get("toolCallId"))
        return {"outcome": {"outcome": "selected", "optionId": pick.get("optionId")} if pick else {"outcome": "cancelled"}}

    # A turn's end.

    def over(self, error=None, stopped=False):
        self.flush()
        # Said of one that was refused, with nothing more to say of it.
        self.deny_words = []
        super().over(error, stopped)

    def broke(self, error):
        if isinstance(error, str):
            error = {"message": error}
        data = error.get("data")
        more = data if isinstance(data, str) else next((data[k] for k in ("details", "message", "error") if isinstance(data.get(k), str)), "") if isinstance(data, dict) else ""
        why = (error.get("message") or "").strip()
        why = more.strip() if more and why.lower() in ("", "internal error") else f"{why}: {more.strip()}" if more and more.strip() not in why else why
        # OpenCode's own models: one limit for all that are free, and for whoever is on the same network. Its server says it
        # begins anew at midnight UTC (retry-after), but OpenCode doesn't pass that on.
        if re.search(r"free usage (limit|exceeded)", why, re.I):
            return super().broke({"message": why, "freeUntil": (int(time.time()) // 86400 + 1) * 86400})
        if error.get("code") == NOT_LOGGED_IN or re.search(r"\b401\b|unauthorized|not logged in|authentication (required|failed)|invalid api key", why, re.I):
            why = f"{self.agent['title']}: not logged in"
        elif re.search(r"ENOTFOUND|ECONN|EAI_AGAIN|ETIMEDOUT|fetch failed|[Uu]nable to connect|network error|socket", why):
            why = "API Error: Connection error: " + why
        elif re.search(r"\b(502|503|529)\b|overloaded", why, re.I):
            why = "API Error: 529 Overloaded: " + why
        elif re.search(r"context (length|window)|too many tokens|prompt is too long", why, re.I):
            why = "Prompt is too long"
        super().broke(why or self.agent["title"] + " gave no answer")


def keeps(name):
    """Each agent has its own sessions of the same chats."""
    base.AGENT = name
    if os.path.basename(base.KEPT) != name:
        base.KEPT = os.path.join(os.path.dirname(base.KEPT), name)


class Silent:
    """In the place of Codex while [base.Chat] begins."""

    def call(self, *_):
        pass


def wait(chat, over):
    """Answers are taken until it's [over]; False if the agent is gone before."""
    while not over():
        where, o = chat.q.get(timeout=60)
        if where == "gone":
            return False
        if where == "codex" and "method" not in o:
            chat.codex.answered(o)
    return True


def about(name):
    """What a chat with it would say at its start. Nothing is asked of a model for it."""
    with tempfile.TemporaryDirectory() as empty:
        chat = Chat(name, {"cwd": empty})
        if not wait(chat, lambda: not chat.opening):
            sys.exit("\n".join(chat.codex.complaints[-4:]) or 1)
        forget(chat, chat.thread)
        os.chdir(base.HOME)
    if chat.why_not:
        sys.exit(str(chat.why_not.get("message")))
    print(base.compact({"models": chat.models}))


def forget(chat, *sessions):
    if "delete" in (chat.can.get("sessionCapabilities") or {}):
        left = [one for one in sessions if one]
        for one in list(left):
            chat.codex.call("session/delete", {"sessionId": one}, lambda r, e: left.pop())
        wait(chat, lambda: not left)
    chat.codex.p.terminate()


def delete(name, id_):
    keeps(name)
    thread = base.state_of(id_).get("thread")
    if os.path.isfile(base.state_file(id_)):
        os.remove(base.state_file(id_))
    if thread:
        with tempfile.TemporaryDirectory() as empty:
            chat = Chat(name, {"cwd": empty})
            if wait(chat, lambda: not chat.opening):
                forget(chat, chat.thread, thread)
            os.chdir(base.HOME)


if __name__ == "__main__":
    what, name = (sys.argv[1:3] + ["", ""])[:2]
    if name not in AGENTS:
        sys.exit(__doc__)
    if what == "run":
        Chat(name, json.loads(sys.argv[3])).run()
    elif what == "about":
        about(name)
    elif what == "delete" and re.fullmatch(r"[0-9a-f-]{36}", sys.argv[3]):
        delete(name, sys.argv[3])
    else:
        sys.exit(__doc__)
