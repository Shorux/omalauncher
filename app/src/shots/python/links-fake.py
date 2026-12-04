#!/usr/bin/python3
"""Made-up Claude Code with services (MCP), in place of proot: links-fake.py <dir> <proot's own arguments>. What they are is in <dir>/links.json."""
import json, os, shlex, sys, time

dir, said = sys.argv[1], " ".join(sys.argv[2:])
ours = os.path.join(dir, "links.json")


def note(*words):
    with open(os.path.join(dir, "log"), "a") as f:
        f.write(" ".join(words) + "\n")


def servers():
    with open(ours) as f:
        return json.load(f)


def keep(all):
    with open(ours, "w") as f:
        json.dump(all, f)


def out(**o):
    print(json.dumps(o), flush=True)


if "claude mcp " in said:
    words = shlex.split(said[said.rindex("claude mcp "):])
    all = servers()
    if words[2] == "add-json":
        name, config = words[5], json.loads(words[6])
        note("add", name, words[6])
        if name in all:
            sys.exit(f"MCP server {name} already exists in user config")
        all[name] = dict(status="needs-auth", source="user", config=config, tools=[])
    else:
        name = words[5]
        note("remove", name)
        all.pop(name)
    keep(all)
    sys.exit(0)

chat = "--no-session-persistence" not in said
note("chat" if chat else "links")
try:
    with open(os.path.join(dir, "settings.json")) as f:
        denied = {r.get("serverName") for r in json.load(f).get("deniedMcpServers", [])}
except FileNotFoundError:
    denied = set()
slow, again = 1, set()


def state(name, one):
    if slow > 0:
        return "pending"
    if one["status"] == "slow":
        return "connected" if name in again else "failed"
    if one["status"] == "needs-auth" and name in again and os.path.exists(os.path.join(dir, "signed")):
        return "connected"
    return one["status"]


for line in sys.stdin:
    d = json.loads(line)
    if d["type"] == "user":
        out(type="system", subtype="init", session_id="00000000-0000-0000-0000-0000000000a1", permissionMode="default", mcp_servers=[dict(name=n, status="connected") for n in servers()])
        out(type="user", isReplay=True, uuid=d["uuid"], message=d["message"])
        out(type="assistant", parent_tool_use_id=None, message=dict(content=[dict(type="text", text="Done")]))
        out(type="result", is_error=False, result="Done")
        continue
    if d["type"] != "control_request":
        continue
    r, answer = d["request"], {}
    name = r.get("serverName")
    if r["subtype"] == "mcp_status":
        # One of them says what it can do only when it's connected anew.
        answer["mcpServers"] = [dict(one, name=n, status=state(n, one), tools=[] if one.get("late") and n not in again else one["tools"]) for n, one in servers().items() if n not in denied]
        slow -= 1
    elif r["subtype"] == "mcp_reconnect":
        note("reconnect", name)
        again.add(name)
    elif r["subtype"] == "mcp_authenticate":
        answer["authUrl"] = "https://claude.ai/start-auth?" + name.replace(" ", "+")
    elif r["subtype"] == "reload_connectors":
        note("reload")
    out(type="control_response", response=dict(subtype="success", request_id=d["request_id"], response=answer))
