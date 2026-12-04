#!/usr/bin/env python3
"""Fork: a made-up `codex app-server`, for codex-chat-test.py and ChatShots: what it does is in the words said to it."""
import sys, json, os
log = open(os.environ["FAKE_LOG"], "a")
n = 0
def out(o): print(json.dumps(o), flush=True)
def tell(m, **p): out({"method": m, "params": {"threadId": thread, **p}})
thread, turn, waits = "t%d" % os.getpid(), None, {}
def item(kind, id_, done=True, **o):
    tell("item/" + ("completed" if done else "started"), item={"type": kind, "id": id_, **o})
def end(status="completed", error=None):
    global turn
    tell("turn/completed", turn={"id": turn, "status": status, "error": error}); turn = None
def say(text):
    item("agentMessage", "m%d" % n, False, text="")
    tell("item/agentMessage/delta", itemId="m%d" % n, delta=text)
    item("agentMessage", "m%d" % n, text=text)
def command(line, then):
    id_ = "c%d" % n
    item("commandExecution", id_, False, command="/bin/bash -lc " + json.dumps(line), status="inProgress", commandActions=[], cwd="/")
    def answered(r):
        yes = r["decision"].startswith("accept")
        if r["decision"] == "cancel": return
        item("commandExecution", id_, command="/bin/bash -lc " + json.dumps(line), status="completed" if yes else "declined", aggregatedOutput="done\n" if yes else None, exitCode=0 if yes else None, commandActions=[], cwd="/")
        then(r["decision"])
    ask("item/commandExecution/requestApproval", answered, itemId=id_, command="/bin/bash -lc " + json.dumps(line))
def change(path, then):
    id_, changes = "f%d" % n, [{"path": path, "kind": {"type": "update", "move_path": None}, "diff": "@@ -1,2 +1,2 @@\n a\n-b\n+c\n"}]
    item("fileChange", id_, False, changes=changes, status="inProgress")
    def answered(r):
        item("fileChange", id_, changes=changes, status="completed" if r["decision"] == "accept" else "declined"); then(r["decision"])
    ask("item/fileChange/requestApproval", answered, itemId=id_)
def ask(method, then, **p):
    id_ = "q%d" % n; waits[id_] = then
    out({"id": id_, "method": method, "params": {"threadId": thread, "turnId": turn, **p}})
def finish(text):
    def then(d): say(text + " " + d); end()
    return then
for line in sys.stdin:
    log.write(line); log.flush()
    o = json.loads(line); m, p, id_ = o.get("method"), o.get("params") or {}, o.get("id"); n += 1
    def yes(**r): out({"id": id_, "result": r})
    if m is None: waits.pop(id_)(o["result"])
    elif m == "model/list": yes(data=[{"id": "gpt-x", "displayName": "GPT-X", "description": "Fast", "isDefault": True, "hidden": False, "supportedReasoningEfforts": [{"reasoningEffort": "low"}]}])
    elif m == "account/rateLimits/read": yes(rateLimits={"primary": {"usedPercent": 7, "windowDurationMins": 10080, "resetsAt": 1900000000}, "secondary": None})
    elif m == "thread/start": yes(thread={"id": thread}, model="gpt-x")
    elif m == "thread/resume": thread = p["threadId"]; yes(thread={"id": thread}, model="gpt-x")
    elif m == "turn/steer" and turn is None: out({"id": id_, "error": {"code": -32600, "message": "no active turn"}})
    elif m == "turn/steer":
        yes(turnId=turn); item("userMessage", "u", clientId=p["clientUserMessageId"], content=[])
    elif m == "turn/interrupt":
        yes(); end("interrupted")
        item("commandExecution", "c-late", command="sleep 9", status="failed", exitCode=-1, aggregatedOutput="", commandActions=[])
    elif m == "thread/compact/start":
        yes(); turn = "T%d" % n; item("contextCompaction", "k", False); item("contextCompaction", "k"); end()
    elif m == "turn/start":
        turn = "T%d" % n; text = p["input"][0]["text"]
        yes(turn={"id": turn}); tell("turn/started", turn={"id": turn}); item("userMessage", "u", clientId=p["clientUserMessageId"], content=[])
        tell("thread/tokenUsage/updated", tokenUsage={"last": {"totalTokens": 500, "inputTokens": 400, "cachedInputTokens": 100, "outputTokens": 100}, "modelContextWindow": 1000})
        if "read" in text: command("cat a.txt", finish("read"))
        elif "wait" in text: item("commandExecution", "c-late", False, command="sleep 9", status="inProgress", commandActions=[])
        elif "touch" in text: command("touch x", finish("touched"))
        elif "edit out" in text: change("/etc/hosts", finish("edited"))
        elif "edit" in text: change("a.txt", finish("edited"))
        elif "limit" in text: end("failed", {"message": "You've used it all", "codexErrorInfo": "usageLimitExceeded"})
        elif "no net" in text: end("failed", {"message": "stream disconnected", "codexErrorInfo": {"responseStreamDisconnected": {"httpStatusCode": None}}})
        elif p["collaborationMode"]["mode"] == "plan": item("plan", "p", text="1. All"); end()
        else: say("Answer to " + text); end()
    elif id_ is not None: yes()
