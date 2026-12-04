#!/usr/bin/env python3
"""Fork: assets/codex-chat.py on a made-up Codex: python3 app/src/shots/python/codex-chat-test.py. No network, no account, no tokens."""

import importlib.util
import json
import os
import queue
import shutil
import subprocess
import sys
import tempfile
import threading
import time
import uuid

BRIDGE = os.path.join(os.path.dirname(os.path.abspath(__file__)), "../../main/assets/codex-chat.py")


spec = importlib.util.spec_from_file_location("bridge", BRIDGE)
bridge = importlib.util.module_from_spec(spec)
sys.dont_write_bytecode = True
spec.loader.exec_module(bridge)

YES = ["ls -la", "cat a.txt | head -5", "rg -n 'foo|bar' src && wc -l x", "sed -n '1,80p' a.kt", "git status --short", "git log --oneline -5", "find . -name '*.py' 2>/dev/null", "wc -l < a.txt", 'grep -rn "a b" .', "pwd; ls"]
NO = ["rm a", "cat a > b", "echo $(rm a)", "ls `rm a`", "find . -delete", "find . -exec rm {} +", "rg --pre ./x a", "sed -i s/a/b/ f", "sed -n '1w x' f", "sed -n '1,5p' -i f", "git log --output=x", "git -c core.pager=x log", "git push", "cat ~/.ssh/id_rsa", "cat .env", "A=b ls", "ls & rm x", "ls\nrm x", "cat <(rm x)", "echo a >>b", "ls || curl x", "sort -o a b", "date -s 1", "./ls", 'echo "$(id)"', "git diff --ext-diff", "bash -c ls", "ls |& rm", "cat a 2>b", "cat < /dev/tcp/1.1.1.1/80", "cat <> a", "cat .codex/auth.json", "git branch -D x", "uniq a b", "env", "echo 'a", ""]
for c in YES:
    assert bridge.only_reads(c), c
for c in NO:
    assert not bridge.only_reads(c), c

top = tempfile.mkdtemp()
work = os.path.join(top, "work")
os.makedirs(work)
fake = os.path.join(top, "codex")
shutil.copy(os.path.join(os.path.dirname(os.path.abspath(__file__)), "codex-fake.py"), fake)
os.chmod(fake, 0o755)
LOG = os.path.join(top, "log")
ENV = dict(os.environ, CODEX_CHAT_STATE=top + "/state", CODEX_CHAT_PROJECTS=top + "/projects", CODEX_CHAT_PROGRAM=fake, FAKE_LOG=LOG)


class Run:
    def __init__(self, **given):
        self.p = subprocess.Popen([sys.executable, BRIDGE, "run", json.dumps({"cwd": work, "mode": "default", **given})], stdin=subprocess.PIPE, stdout=subprocess.PIPE, text=True, env=ENV)
        self.q, self.id, self.n = queue.Queue(), None, 0
        self.respond = lambda r: {"behavior": "allow", "updatedInput": r["input"]}
        self.asked = []
        threading.Thread(target=lambda: [self.q.put(json.loads(line)) for line in self.p.stdout], daemon=True).start()

    def send(self, o):
        self.p.stdin.write(json.dumps(o) + "\n")
        self.p.stdin.flush()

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

    def request(self, **r):
        self.n += 1
        id_ = f"r{self.n}"
        self.send({"type": "control_request", "request_id": id_, "request": r})
        return self.until(lambda o: o["type"] == "control_response" and o["response"]["request_id"] == id_)[-1]["response"]

    def end(self):
        self.p.stdin.close()
        self.p.wait(10)


def calls(method):
    return [o["params"] for o in map(json.loads, open(LOG)) if o.get("method") == method]


def written(id_):
    path = next(os.path.join(d, id_ + ".jsonl") for d, _, files in os.walk(top + "/projects") if id_ + ".jsonl" in files)
    return [json.loads(line) for line in open(path)]


def is_(a, b):
    assert a == b, f"{a!r} isn't {b!r}"


s = Run()
is_([m["value"] for m in s.request(subtype="initialize")["response"]["models"]], ["default", "gpt-x"])
first = s.say("hello")
got = s.until()
is_(got[-1]["result"], "Answer to hello")
is_([o["uuid"] for o in got if o.get("isReplay")], [first])
assert all(p["approvalPolicy"] == "untrusted" for p in calls("thread/start") + calls("turn/start"))

# What only reads isn't asked of, the rest is.
s.say("read")
is_(s.until()[-1]["result"], "read accept")
is_(s.asked, [])
s.say("touch")
is_(s.until()[-1]["result"], "touched accept")
is_(s.asked.pop()["input"], {"command": "touch x"})
s.respond = lambda r: {"behavior": "deny", "message": "no, and: call it y"}
s.say("touch")
# It was done before it could hear why, so that's a turn of its own.
is_(s.until()[-1]["result"], "Answer to no, and: call it y")
s.respond = lambda r: {"behavior": "allow", "updatedInput": r["input"]}
s.asked.clear()

s.request(subtype="get_usage")
is_(sum("call it y" in p["input"][0]["text"] for p in calls("turn/start")), 1)

# Just "no" is nothing to go on with once it's done.
turns = len(calls("turn/start"))
s.respond = lambda r: {"behavior": "deny", "message": "The user said no to this. Say what you'd do."}
s.say("touch late")
is_(s.until()[-1]["result"], "touched decline")
s.request(subtype="get_usage")
is_(len(calls("turn/start")), turns + 1)
s.respond = lambda r: {"behavior": "allow", "updatedInput": r["input"]}
s.asked.clear()

# Edits: asked of, or only those outside of the folder.
s.say("edit")
s.until()
is_(s.asked.pop(), {"subtype": "can_use_tool", "tool_name": "Edit", "input": {"file_path": work + "/a.txt", "old_string": "a\nb", "new_string": "a\nc"}, "permission_suggestions": []})
is_(s.request(subtype="set_permission_mode", mode="auto")["subtype"], "error")
s.request(subtype="set_permission_mode", mode="acceptEdits")
s.say("edit")
s.until()
is_(s.asked, [])
s.say("edit out")
s.until()
is_(s.asked.pop()["input"]["file_path"], "/etc/hosts")

# Said while it works: taken back, or read with the next step.
s.say("wait")
s.until(lambda o: o["type"] == "assistant")
back = s.say("later")
is_(s.request(subtype="cancel_async_message", message_uuid=back)["response"], {"cancelled": True})
late = s.say("sooner")
s.request(subtype="background_tasks")
s.until(lambda o: o.get("isReplay") and o["uuid"] == late)
s.request(subtype="interrupt")
assert s.until()[-1]["is_error"]
is_(len(calls("thread/backgroundTerminals/clean")), 1)
s.say("hello again")
# The late end of the stopped command is no new step.
is_([o for o in s.until() if o["type"] == "assistant" and o["message"]["content"][0]["type"] == "tool_use"], [])

# A plan, agreed to.
s.request(subtype="set_permission_mode", mode="plan")
s.respond = lambda r: {"behavior": "allow", "updatedInput": r["input"], "updatedPermissions": [{"type": "setMode", "mode": "acceptEdits"}]}
s.say("think")
got = s.until()
is_(s.asked.pop()["input"], {"plan": "1. All"})
is_([o["permissionMode"] for o in got if o.get("subtype") == "status" and "permissionMode" in o], ["acceptEdits"])
is_(got[-1]["result"], "Answer to The user agrees to the plan. Carry it out.")

# Why there's no answer.
s.say("limit")
got = s.until()
is_([o["rate_limit_info"]["status"] for o in got if o["type"] == "rate_limit_event"], ["rejected"])
is_([o["error"] for o in got if o.get("is_api_error_message")], ["rate_limit"])
s.say("no net")
assert s.until()[-1]["result"].startswith("API Error: Connection error")
is_(s.request(subtype="get_context_usage")["response"]["percentage"], 50)
is_(s.request(subtype="get_usage")["response"]["rate_limits"]["seven_day"]["utilization"], 7)
s.say("/compact")
assert any(o.get("subtype") == "compact_boundary" for o in s.until())
s.request(subtype="rename_session", title="Name")
s.end()

# What's written down is whole: each has its parent, and each step its result.
lines = written(s.id)
is_(lines[-1]["customTitle"], "Name")
said = [o for o in lines if "parentUuid" in o]
is_([o["parentUuid"] for o in said], [None] + [o["uuid"] for o in said[:-1]])
blocks = [b for o in said for b in (o["message"]["content"] if isinstance(o["message"]["content"], list) else [])]
is_(sorted(b["id"] for b in blocks if b["type"] == "tool_use"), sorted(b["tool_use_id"] for b in blocks if b["type"] == "tool_result"))
assert not any("agrees to the plan" in str(o["message"]["content"]) for o in said if o["type"] == "user")

# It goes on with its own thread, unless the chat went on without it.
s2 = Run(id=s.id)
s2.say("once more")
is_(s2.until()[-1]["result"], "Answer to once more")
s2.end()
is_((len(calls("thread/resume")), calls("thread/inject_items")), (1, []))
old = json.load(open(f"{top}/state/{s.id}.json"))["thread"]
path = next(os.path.join(d, s.id + ".jsonl") for d, _, files in os.walk(top + "/projects") if s.id + ".jsonl" in files)
with open(path, "a") as f:
    # Claude Code has lines of its own between, which lead from one to the next.
    f.write(json.dumps({"parentUuid": written(s.id)[-1]["uuid"], "isSidechain": False, "type": "system", "subtype": "turn_duration", "uuid": "between"}) + "\n")
    f.write(json.dumps({"parentUuid": "between", "isSidechain": False, "type": "user", "uuid": "by-claude", "message": {"role": "user", "content": "said to Claude"}}) + "\n")
s3 = Run(id=s.id)
s3.say("and now")
s3.until()
s3.end()
told = calls("thread/inject_items")[0]["items"]
is_((told[0]["content"][0]["text"], told[-1]["content"][0]["text"].splitlines()[-1]), ("hello", "said to Claude"))
assert any("<earlier_work>" in i["content"][0]["text"] and "touch x" in i["content"][0]["text"] for i in told)
is_(calls("thread/delete"), [{"threadId": old}])

# A message changed by the user: what came after it is as if it hadn't been.
s4 = Run(id=s.id, at=said[1]["uuid"])
s4.say("instead")
s4.until()
s4.end()
is_([i["content"][0]["text"] for i in calls("thread/inject_items")[-1]["items"]], ["hello", "Answer to hello"])
is_(next(o for o in written(s.id) if o.get("message", {}).get("content") == "instead")["parentUuid"], said[1]["uuid"])
o = json.loads(subprocess.run([sys.executable, BRIDGE, "about"], env=ENV, check=True, timeout=20, stdout=subprocess.PIPE, text=True).stdout)
is_((o["models"][1]["value"], o["rate_limits"]["seven_day"]["utilization"]), ("gpt-x", 7))
subprocess.run([sys.executable, BRIDGE, "delete", s.id], env=ENV, check=True, timeout=20)
is_((len(calls("thread/delete")), os.listdir(top + "/state")), (3, []))
print("all is well")
