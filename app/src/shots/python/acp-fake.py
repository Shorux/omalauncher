#!/usr/bin/env python3
"""Fork: a made-up agent that speaks ACP as OpenCode 2.4 does, for acp-chat-test.py and ChatShots. What it does is in what's said to it."""

import json
import os
import sys
import threading
import time
import uuid

log = open(os.environ["FAKE_LOG"], "a")
lock = threading.Lock()
answers = {}
state = {"stop": False, "model": "opencode/big-pickle", "mode": "build", "n": 0}
KNOWN = os.environ["FAKE_LOG"] + ".sessions"


def send(o):
    with lock:
        sys.stdout.write(json.dumps({"jsonrpc": "2.0", **o}) + "\n")
        sys.stdout.flush()


def update(session, what, /, **o):
    send({"method": "session/update", "params": {"sessionId": session, "update": {"sessionUpdate": what, **o}}})


def options():
    return [
        {"id": "model", "name": "Model", "category": "model", "type": "select", "currentValue": state["model"], "options": [{"value": v, "name": n} for v, n in (("opencode/big-pickle", "OpenCode / Big Pickle"), ("opencode/deepseek-v4.1-flash-free", "OpenCode / DeepSeek V4.1 Flash Free"), ("opencode/iceman-free", "OpenCode / Iceman Free"))]},
        {"id": "mode", "name": "Session Mode", "category": "mode", "type": "select", "currentValue": state["mode"], "options": [{"value": "build", "name": "Build"}, {"value": "plan", "name": "Plan"}]},
    ]


def ask(session, call):
    state["n"] += 1
    id_ = state["n"]
    answers[id_] = threading.Event()
    send({"id": id_, "method": "session/request_permission", "params": {"sessionId": session, "toolCall": call, "options": [{"optionId": "once", "kind": "allow_once", "name": "Allow once"}, {"optionId": "always", "kind": "allow_always", "name": "Always allow"}, {"optionId": "reject", "kind": "reject_once", "name": "Reject"}]}})
    answers[id_].wait()
    outcome = answers.pop(id_).said["outcome"]
    return outcome.get("optionId") or outcome["outcome"]


def said(session, words):
    id_ = uuid.uuid4().hex
    for word in words.split(" "):
        update(session, "agent_message_chunk", messageId=id_, content={"type": "text", "text": word + " "})


def step(session, name, kind, title, raw, where, does, content=()):
    """True if it was agreed to."""
    id_ = "call_" + uuid.uuid4().hex[:12]
    update(session, "tool_call", toolCallId=id_, name=name, title=name, kind=kind, status="pending", locations=[], rawInput={})
    call = {"toolCallId": id_, "name": name, "title": title, "kind": kind, "locations": [{"path": p} for p in where], "rawInput": raw}
    update(session, "tool_call_update", status="in_progress", **call)
    answer = ask(session, {**call, "status": "pending", **({"content": list(content)} if content else {})})
    if answer not in ("once", "always"):
        update(session, "tool_call_update", toolCallId=id_, status="failed", content=[{"type": "content", "content": {"type": "text", "text": "The user declined this tool call"}}], rawOutput={"error": "declined"})
        return False
    text, code = does()
    update(session, "tool_call_update", toolCallId=id_, status="completed", content=[{"type": "content", "content": {"type": "text", "text": text}}, *content], rawOutput={"metadata": {"exit": code}} if kind == "execute" else {})
    return True


def turn(id_, session, cwd, prompt):
    text = prompt[0]["text"]
    words = text.rsplit("\n\n", 1)[-1] if "\n\nВложения" not in text else text.split("\n\nВложения")[0].rsplit("\n\n", 1)[-1]
    how = "end_turn"

    def write(path, new):
        with open(path, "w") as f:
            f.write(new)
        return "Edited", 0

    if words.startswith("run "):
        command = words[4:]
        if not step(session, "shell", "execute", command, {"command": command, "cwd": cwd}, [cwd], lambda: ("out of " + command, 3 if "bad" in command else 0)):
            how = "cancelled"
        else:
            said(session, "Ran it.")
    elif words == "edit":
        path = os.path.join(cwd, "a.txt")
        old = open(path).read()
        new = old.replace("two", "TWO")
        if not step(session, "edit", "edit", "a.txt", {"path": "a.txt", "oldString": "two", "newString": "TWO"}, [path], lambda: write(path, new), [{"type": "diff", "path": path, "oldText": old, "newText": new}]):
            how = "cancelled"
        else:
            said(session, "Changed it.")
    elif words.startswith("read "):
        path = words[5:]
        if not step(session, "read", "read", path, {"path": path}, [path], lambda: ("1: x", 0)):
            how = "cancelled"
        else:
            said(session, "Read it.")
    elif words == "blind":
        if not step(session, "patch", "edit", "patch", {}, [cwd], lambda: ("patched", 0)):
            how = "cancelled"
    elif words == "long":
        said(session, "Begun.")
        while not state["stop"]:
            time.sleep(0.02)
        how = "cancelled"
    elif words == "todo":
        update(session, "plan", entries=[{"content": "First", "status": "completed"}, {"content": "Second", "status": "in_progress"}])
        said(session, "Planned.")
    elif words == "no net":
        return send({"id": id_, "error": {"code": -32603, "message": "Internal error", "data": {"details": "fetch failed: ECONNREFUSED"}}})
    elif words == "spent":
        return send({"id": id_, "error": {"code": -32603, "message": "Internal error", "data": {"message": "Free usage limit reached. Connect a provider or subscribe to OpenCode Go to keep going, or switch models."}}})
    elif words == "out":
        return send({"id": id_, "error": {"code": -32000, "message": "Authentication required"}})
    elif text == "/compact":
        pass
    else:
        update(session, "agent_thought_chunk", messageId="t", content={"type": "text", "text": "Hm."})
        said(session, f"You said: {words}")
    if state["stop"]:
        how = "cancelled"
    update(session, "usage_update", used=6784, size=200000)
    send({"id": id_, "result": {"stopReason": how, "usage": {"inputTokens": 688, "outputTokens": 149, "cachedReadTokens": 5947, "totalTokens": 6784}}})


cwds = {}
for line in sys.stdin:
    o = json.loads(line)
    log.write(json.dumps(o) + "\n")
    log.flush()
    method, p, id_ = o.get("method"), o.get("params") or {}, o.get("id")
    if method is None:
        answers[id_].said = o["result"]
        answers[id_].set()
    elif method == "initialize":
        can = {"loadSession": True, "promptCapabilities": {"image": True}, "sessionCapabilities": {"delete": {}, **({} if os.environ.get("FAKE_LOADS") else {"resume": {}})}}
        send({"id": id_, "result": {"protocolVersion": 1, "agentCapabilities": can, "authMethods": []}})
    elif method == "session/new":
        if os.environ.get("FAKE_OUT"):
            send({"id": id_, "error": {"code": -32000, "message": "Authentication required"}})
            continue
        session = "ses_" + uuid.uuid4().hex[:12]
        cwds[session] = p["cwd"]
        with open(KNOWN, "a") as f:
            f.write(session + "\n")
        send({"id": id_, "result": {"sessionId": session, "configOptions": options()}})
    elif method in ("session/resume", "session/load"):
        if p["sessionId"] not in open(KNOWN).read().split():
            send({"id": id_, "error": {"code": -32602, "message": "no such session"}})
            continue
        cwds[p["sessionId"]] = p["cwd"]
        if method == "session/load":
            said(p["sessionId"], "Said long ago.")
        send({"id": id_, "result": {"configOptions": options()}})
    elif method == "session/set_config_option":
        state[p["configId"]] = p["value"]
        send({"id": id_, "result": {"configOptions": options()}})
    elif method == "session/prompt":
        state["stop"] = False
        threading.Thread(target=turn, args=(id_, p["sessionId"], cwds[p["sessionId"]], p["prompt"]), daemon=True).start()
    elif method == "session/cancel":
        state["stop"] = True
    elif id_ is not None:
        send({"id": id_, "result": {}})
