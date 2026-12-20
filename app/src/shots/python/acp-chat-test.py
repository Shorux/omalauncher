#!/usr/bin/env python3
"""Fork: assets/acp-chat.py on a made-up agent: python3 app/src/shots/python/acp-chat-test.py. No network, no account, no tokens."""

import json
import os
import queue
import re
import shutil
import subprocess
import sys
import tempfile
import threading
import time
import uuid

HERE = os.path.dirname(os.path.abspath(__file__))
BRIDGE = os.path.join(HERE, "../../main/assets/acp-chat.py")
top = tempfile.mkdtemp()
work = os.path.join(top, "work")
os.makedirs(work)
fake = os.path.join(top, "agent")
shutil.copy(os.path.join(HERE, "acp-fake.py"), fake)
os.chmod(fake, 0o755)
LOG = os.path.join(top, "log")
ENV = dict(os.environ, CODEX_CHAT_STATE=top + "/state/codex", CODEX_CHAT_PROJECTS=top + "/projects", ACP_CHAT_PROGRAM=fake, FAKE_LOG=LOG)


class Run:
    def __init__(self, env=None, **given):
        self.p = subprocess.Popen([sys.executable, "-B", BRIDGE, "run", "opencode", json.dumps({"cwd": work, "mode": "default", "prompt": "Be brief.", **given})], stdin=subprocess.PIPE, stdout=subprocess.PIPE, text=True, env={**ENV, **(env or {})})
        self.q, self.id = queue.Queue(), None
        self.respond = lambda r: {"behavior": "allow", "updatedInput": r["input"]}
        self.asked = []
        threading.Thread(target=lambda: [self.q.put(json.loads(line)) for line in self.p.stdout], daemon=True).start()

    def send(self, o):
        self.p.stdin.write(json.dumps(o) + "\n")
        self.p.stdin.flush()

    def control(self, **request):
        id_ = uuid.uuid4().hex
        self.send({"type": "control_request", "request_id": id_, "request": request})
        return next(o for o in reversed(self.until(lambda o: o["type"] == "control_response" and o["response"]["request_id"] == id_)))["response"]

    def say(self, text):
        id_ = str(uuid.uuid4())
        self.send({"type": "user", "uuid": id_, "message": {"role": "user", "content": text}})
        return id_

    def until(self, stop=lambda o: o["type"] == "result"):
        got = []
        while True:
            o = self.q.get(timeout=20)
            got.append(o)
            self.id = o.get("session_id", self.id)
            if o["type"] == "control_request":
                self.asked.append(o["request"])
                r = self.respond(o["request"])
                if r:
                    self.send({"type": "control_response", "response": {"subtype": "success", "request_id": o["request_id"], "response": r}})
            if stop(o):
                return got

    def turn(self, text):
        self.asked.clear()
        self.say(text)
        return self.until()

    def end(self):
        self.p.stdin.close()
        assert self.p.wait(10) == 0


def words(got):
    return [b["text"] for o in got if o["type"] == "assistant" for b in o["message"]["content"] if b["type"] == "text"]


def tools(got):
    return [(b["name"], b["input"]) for o in got if o["type"] == "assistant" for b in o["message"]["content"] if b["type"] == "tool_use"]


def results(got):
    return [(b["content"], b["is_error"]) for o in got if o["type"] == "user" and isinstance(o["message"]["content"], list) for b in o["message"]["content"]]


def sent(method):
    return [o["params"] for o in map(json.loads, open(LOG)) if o.get("method") == method]


def written(id_):
    path = next(os.path.join(d, f) for d, _, files in os.walk(top + "/projects") for f in files if f == id_ + ".jsonl")
    return [json.loads(line) for line in open(path)]


def say_no(words=""):
    return lambda r: {"behavior": "deny", "message": words}


# Its models: the one that keeps nothing goes first, though the agent has another.
a = Run()
models = a.control(subtype="initialize")["response"]["models"]
assert models[0]["value"] == "default" and models[0]["description"].startswith("DeepSeek V4.1 Flash · "), models
assert "learns" in next(m for m in models if m["value"] == "opencode/big-pickle")["description"]

# Words, with what the launcher says of itself before the first of them, and not in the chat.
got = a.turn("hello")
assert words(got) == ["You said: hello"], got
assert got[-1] == {**got[-1], "subtype": "success", "result": "You said: hello"}
assert "".join(o["event"]["delta"]["text"] for o in got if o["type"] == "stream_event" and (o["event"].get("delta") or {}).get("type") == "text_delta").strip() == "You said: hello"
assert any((o["event"].get("delta") or {}).get("thinking") == "Hm." for o in got if o["type"] == "stream_event")
assert "Be brief." in sent("session/prompt")[0]["prompt"][0]["text"]
assert sent("session/set_config_option") == [{"sessionId": sent("session/prompt")[0]["sessionId"], "configId": "model", "value": "opencode/deepseek-v4.1-flash-free"}]
assert [o["message"]["content"] for o in written(a.id) if o["type"] == "user"] == ["hello"] and all(o["agent"] == "opencode" for o in written(a.id))
a.turn("again")
assert sent("session/prompt")[1]["prompt"][0]["text"] == "again"
assert a.control(subtype="get_context_usage")["response"]["totalTokens"] == 6784

# What only reads isn't asked of; the rest is, and what's agreed to for the chat isn't asked again.
open(work + "/a.txt", "w").write("one\ntwo\nthree\n")
got = a.turn("run ls -la")
assert not a.asked and tools(got) == [("Bash", {"command": "ls -la"})] and results(got) == [("out of ls -la", False)], got
got = a.turn("run touch b")
assert [(r["tool_name"], r["input"]) for r in a.asked] == [("Bash", {"command": "touch b"})], a.asked
got = a.turn("run make bad")
assert results(got) == [("Exit code 3\nout of make bad", True)], got
a.respond = lambda r: {"behavior": "allow", "updatedInput": r["input"], "updatedPermissions": r["permission_suggestions"]}
a.turn("run touch c")
assert len(a.asked) == 1
a.turn("run touch c")
assert not a.asked
a.turn("run touch c; rm d")
assert len(a.asked) == 1, "only that very one"
assert all(json.loads(line)["result"]["outcome"].get("optionId") != "always" for line in open(LOG) if '"outcome"' in line), "the agent remembers nothing"
a.turn("read " + work + "/a.txt")
assert not a.asked
a.turn("read /root/.ssh/id_rsa")
assert len(a.asked) == 1 and a.asked[0]["tool_name"] == "Read"
os.symlink("/root/.ssh/id_rsa", work + "/plain.txt")
a.turn("read " + work + "/plain.txt")
assert len(a.asked) == 1, "by another name, too"

# No, and no with words, which it's told at once.
a.respond = say_no()
got = a.turn("run rm a.txt")
assert results(got)[0][1] and got[-1]["subtype"] == "success", got
a.respond = say_no("Use trash")
got = a.turn("run rm a.txt")
assert results(got) == [("Use trash", True)] and "Use trash" in words(got)[-1], got
assert not any("with these words" in json.dumps(o["message"]["content"]) for o in written(a.id) if o["type"] == "user"), "the user said only no"

# Changes: seen before they're agreed to, and without a question where that's chosen.
a.respond = lambda r: {"behavior": "allow", "updatedInput": r["input"]}
got = a.turn("edit")
edit = {"file_path": work + "/a.txt", "old_string": "one\ntwo\nthree", "new_string": "one\nTWO\nthree"}
assert a.asked[0]["tool_name"] == "Edit" and "TWO" in a.asked[0]["input"]["new_string"], a.asked
assert [t[0] for t in tools(got)] == ["Edit"] and "TWO" in tools(got)[0][1]["new_string"] and open(work + "/a.txt").read() == "one\nTWO\nthree\n", got
assert len(results(got)) == 1
open(work + "/a.txt", "w").write("one\ntwo\nthree\n")
assert a.control(subtype="set_permission_mode", mode="acceptEdits")["subtype"] == "success"
a.turn("edit")
assert not a.asked and "TWO" in open(work + "/a.txt").read()
a.turn("run touch e")
assert len(a.asked) == 1, "a command is no change to a file"
got = a.turn("blind")
assert not a.asked and results(got)[0][1], "nothing is agreed to unseen"

# To look only: it's told so, and what isn't looking is refused whatever it thinks of it.
a.control(subtype="set_permission_mode", mode="plan")
got = a.turn("run touch f")
assert not a.asked and results(got)[0][1] and sent("session/set_config_option")[-1]["value"] == "plan", got
a.turn("run ls")
assert not a.asked
a.control(subtype="set_permission_mode", mode="default")
a.turn("run touch f")
assert len(a.asked) == 1 and sent("session/set_config_option")[-1]["value"] == "build"
assert a.control(subtype="set_permission_mode", mode="auto")["subtype"] == "error"

# Stopped, and what was said meanwhile goes on.
a.say("long")
a.until(lambda o: o["type"] == "stream_event" and (o["event"].get("delta") or {}).get("text", "").startswith("Begun"))
a.say("after")
assert a.control(subtype="interrupt")["subtype"] == "success"
got = a.until()
assert got[-1]["is_error"]
assert words(a.until()) == ["You said: after"]
a.respond = lambda r: None
a.say("run touch g")
a.until(lambda o: o["type"] == "control_request")
a.control(subtype="interrupt")
got = a.until()
assert got[-1]["is_error"], got
a.respond = lambda r: {"behavior": "allow", "updatedInput": r["input"]}

# The rest.
got = a.turn("todo")
assert tools(got) == [("TodoWrite", {"todos": [{"content": "First", "status": "completed", "activeForm": "First"}, {"content": "Second", "status": "in_progress", "activeForm": "Second"}]})], got
got = a.turn("/compact")
assert any(o.get("subtype") == "compact_boundary" for o in got) and sent("session/prompt")[-1]["prompt"] == [{"type": "text", "text": "/compact"}], got
got = a.turn("no net")
assert words(got)[0].startswith("API Error: Connection error: fetch failed") and got[-1]["is_error"], got
got = a.turn("spent")
assert re.fullmatch(r"You've hit your free limit · resets \d{4}-\d\d-\d\dT00:00:00Z", words(got)[0]) and got[-1]["is_error"], got
assert next(o for o in got if o["type"] == "rate_limit_event")["rate_limit_info"]["resetsAt"] > time.time(), got
got = a.turn("out")
assert words(got) == ["OpenCode: not logged in"], got
open(work + "/p.png", "wb").write(b"png")
a.turn("look\n\nВложения (открой и посмотри их):\n" + work + "/p.png")
assert [b["type"] for b in sent("session/prompt")[-1]["prompt"]] == ["text", "image"]
a.turn("run touch g")
for o in written(a.id):
    assert o["sessionId"] == a.id
steps = [b["id"] for o in written(a.id) if o["type"] == "assistant" for b in o["message"]["content"] if b["type"] == "tool_use"]
came = [b["tool_use_id"] for o in written(a.id) if o["type"] == "user" and isinstance(o["message"]["content"], list) for b in o["message"]["content"] if b["type"] == "tool_result"]
assert sorted(steps) == sorted(came) and len(set(steps)) == len(steps), "each step has its result, and Claude can go on from here"
a.end()

# The chat goes on in the same session; one that only tells all of it again is listened to from where it's over.
for env, by in ({}, "session/resume"), ({"FAKE_LOADS": "1"}, "session/load"):
    b = Run(env, id=a.id)
    got = b.turn("more")
    assert words(got) == ["You said: more"], got
    assert sent(by)[-1]["sessionId"] == sent("session/prompt")[0]["sessionId"] and sent("session/prompt")[-1]["prompt"][0]["text"] == "more"
    b.end()
# It went on without it: a new session is told all of it.
path = next(os.path.join(d, f) for d, _, files in os.walk(top + "/projects") for f in files)
last = written(a.id)[-1]
with open(path, "a") as f:
    f.write(json.dumps({**last, "uuid": str(uuid.uuid4()), "parentUuid": last["uuid"], "type": "user", "message": {"role": "user", "content": "Said to Claude"}}) + "\n")
b = Run(id=a.id)
b.turn("and now")
told = sent("session/prompt")[-1]["prompt"][0]["text"]
assert "Said to Claude" in told and "Be brief." in told and told.endswith("\n\nand now") and told.count("and now") == 1, told[-400:]
b.end()

# Signed out from the start: it says so in the chat, and again when it's asked again.
c = Run({"FAKE_OUT": "1"})
assert c.control(subtype="initialize")["response"]["models"] == []
for _ in range(2):
    got = c.turn("hello")
    assert words(got) == ["OpenCode: not logged in"] and got[-1]["is_error"], got
c.end()

said = json.loads(subprocess.run([sys.executable, "-B", BRIDGE, "about", "opencode"], env=ENV, capture_output=True, text=True, check=True).stdout)
assert said["models"] == models and len(sent("session/delete")) == 1
before = os.path.join(top, "state/opencode", a.id + ".json")
assert os.path.isfile(before)
subprocess.run([sys.executable, "-B", BRIDGE, "delete", "opencode", a.id], env=ENV, check=True)
assert not os.path.isfile(before) and len(sent("session/delete")) == 3
assert subprocess.run([sys.executable, "-B", BRIDGE, "run", "nobody", "{}"], env=ENV, capture_output=True).returncode
shutil.rmtree(top)
print("ok")
