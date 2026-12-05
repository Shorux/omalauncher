#!/usr/bin/env python3
# Fork: assets/chat-device.py against a made-up computer: "ssh" runs the command here, with that computer's home.
import base64
import json
import os
import subprocess
import sys
import tempfile

ROOT = os.path.dirname(os.path.abspath(__file__))
SCRIPT = os.path.join(ROOT, "../../main/assets/chat-device.py")

tmp = tempfile.mkdtemp()
here = os.path.join(tmp, "phone")
there = os.path.join(tmp, "mac")
os.makedirs(os.path.join(here, ".config/omalauncher"))
fake = os.path.join(tmp, "ssh")
with open(fake, "w") as f:
    # ssh -T -o … -o … HOST COMMAND: the last is what's run there.
    f.write('#!/bin/sh\nfor last; do :; done\ncd "%s" && HOME="%s" exec sh -c "$last"\n' % (there, there))
os.chmod(fake, 0o755)
env = dict(os.environ, HOME=here, OMARCHAT_SSH=fake)


def run(*args, ok=True):
    p = subprocess.run([sys.executable, "-B", SCRIPT, *args], env=env, capture_output=True, text=True, timeout=60)
    assert (p.returncode == 0) == ok, p.stderr
    return p.stdout


# Without the file there are none, and nothing is asked.
assert json.loads(run("list")) == {"devices": []}
with open(os.path.join(here, ".config/omalauncher/chat-devices.toml"), "w") as f:
    f.write('[[device]]\nname = "Мак"\nssh = "mac"\nvpn = "tailscale"\n')

project = os.path.join(there, ".claude/projects/-Users-demo-app")
os.makedirs(project)
picture = base64.b64encode(os.urandom(30000)).decode()
lines = [
    {"type": "user", "cwd": "/Users/demo/app", "sessionId": "c1", "message": {"role": "user", "content": "Почему падает сборка?"}},
    {"type": "user", "cwd": "/Users/demo/app", "message": {"role": "user", "content": [{"type": "image", "source": {"type": "base64", "media_type": "image/png", "data": picture}}]}},
    {"type": "custom-title", "customTitle": "Сборка"},
]
chat = os.path.join(project, "c1.jsonl")
with open(chat, "w") as f:
    f.write("".join(json.dumps(o, ensure_ascii=False) + "\n" for o in lines))
os.utime(chat, (1700000000, 1700000000))
# Scratch chats of its own aren't the user's.
os.makedirs(os.path.join(there, ".claude/projects/-private-tmp"))
with open(os.path.join(there, ".claude/projects/-private-tmp/t.jsonl"), "w") as f:
    f.write('{"type":"user","cwd":"/private/tmp"}\n')

got = json.loads(run("sync"))["devices"][0]
assert got["home"] == there and got["folders"] == ["/Users/demo/app"] and got["error"] == "", got
mirror = os.path.join(here, ".claude/projects/-Users-demo-app/c1.jsonl")
kept = [json.loads(line) for line in open(mirror)]
assert len(kept) == 3 and kept[2]["customTitle"] == "Сборка", kept
# The picture's data stays there; the rest of it comes.
assert kept[1]["message"]["content"][0]["source"]["data"] == "" and kept[1]["message"]["content"][0]["source"]["media_type"] == "image/png"
assert os.path.getmtime(mirror) == 1700000000
assert not os.path.exists(os.path.join(here, ".claude/projects/-private-tmp"))

# What's said after only adds to it; a line still being written waits.
with open(chat, "a") as f:
    f.write(json.dumps({"type": "assistant", "message": {"content": [{"type": "text", "text": "Готово"}]}}) + "\n" + '{"type":"assis')
run("sync", "mac", "c1")
kept = [json.loads(line) for line in open(mirror)]
assert len(kept) == 4 and kept[3]["message"]["content"][0]["text"] == "Готово", kept
with open(chat, "a") as f:
    f.write('tant"}\n')
run("sync")
assert len(open(mirror).readlines()) == 5

# A chat run from here gets a card in the Claude app there (its Code tab lists those), once; without the app, nothing.
cards = os.path.join(there, "Library/Application Support/Claude/claude-code-sessions/acc/org")
os.makedirs(cards)
with open(os.path.join(cards, "local_old.json"), "w") as f:
    json.dump({"sessionId": "local_old", "cliSessionId": "other", "title": "Своё"}, f)
run("sync", "mac", "c1")
made = [json.load(open(os.path.join(cards, n))) for n in os.listdir(cards) if n != "local_old.json"]
assert len(made) == 1 and made[0]["cliSessionId"] == "c1" and made[0]["title"] == "Сборка" and made[0]["cwd"] == "/Users/demo/app", made
assert made[0]["sessionId"].startswith("local_") and not made[0]["isArchived"]
run("sync", "mac", "c1")
assert len(os.listdir(cards)) == 2
# A plain sync, as the list's, makes none.
run("sync")
assert len(os.listdir(cards)) == 2

# One deleted on the phone isn't brought again.
os.remove(mirror)
with open(chat, "a") as f:
    f.write('{"type":"user"}\n')
run("sync")
assert not os.path.exists(mirror)

# Older ones come when asked: more of the newest not here yet, or those with some words in them.
for i in range(30):
    old = os.path.join(project, "o%d.jsonl" % i)
    with open(old, "w") as f:
        f.write(json.dumps({"type": "user", "cwd": "/Users/demo/app", "message": {"content": "Квокка" if i in (2, 20) else "Чат %d" % i}}, ensure_ascii=False) + "\n")
    os.utime(old, (1600000000 + i, 1600000000 + i))
got = json.loads(run("sync"))["devices"][0]
assert got["total"] == 30 and got["have"] == 24, got
assert not os.path.exists(os.path.join(here, ".claude/projects/-Users-demo-app/o5.jsonl"))
said = json.loads(run("find", "mac", "КВОККА"))
assert said["found"] == ["o20", "o2"] and said["devices"][0]["have"] == 25, said
assert os.path.exists(os.path.join(here, ".claude/projects/-Users-demo-app/o2.jsonl"))
said = json.loads(run("more", "mac"))
assert said["devices"][0]["have"] == 30 and said["found"] == [], said
assert json.loads(run("list"))["devices"][0]["have"] == 30

# A git worktree's chats are of its repository: which it is comes too, as the worktree may be gone later.
repo = os.path.join(there, "src/app")
os.makedirs(os.path.join(repo, ".git/worktrees/fix"))
tree = os.path.join(there, "src/app-wt/fix")
os.makedirs(tree)
with open(os.path.join(tree, ".git"), "w") as f:
    f.write("gitdir: %s/.git/worktrees/fix\n" % repo)
os.makedirs(os.path.join(tree, "tools"))
with open(os.path.join(project, "w1.jsonl"), "w") as f:
    f.write(json.dumps({"type": "user", "cwd": tree, "message": {"content": "Ветка"}}) + "\n")
with open(os.path.join(project, "w2.jsonl"), "w") as f:
    f.write(json.dumps({"type": "user", "cwd": tree + "/tools", "message": {"content": "Её папка"}}) + "\n")
got = json.loads(run("sync"))["devices"][0]
assert got["worktrees"] == {tree: repo, tree + "/tools": repo}, got
# A folder in a repository is of it.
os.makedirs(os.path.join(repo, "docs"))
with open(os.path.join(project, "w3.jsonl"), "w") as f:
    f.write(json.dumps({"type": "user", "cwd": repo + "/docs", "message": {"content": "Её документы"}}) + "\n")
assert json.loads(run("sync"))["devices"][0]["worktrees"][repo + "/docs"] == repo
os.remove(os.path.join(tree, ".git"))
assert json.loads(run("sync"))["devices"][0]["worktrees"] == {tree: repo, tree + "/tools": repo, repo + "/docs": repo}

# A file given to it goes there.
given = os.path.join(here, "фото 1.png")
with open(given, "wb") as f:
    f.write(b"png")
where = json.loads(run("put", "mac", given))
assert where == [os.path.join(there, "Downloads/Omarchat/фото 1.png")], where
assert open(where[0], "rb").read() == b"png"

# A computer that doesn't answer: said, and nothing breaks.
os.remove(fake)
got = json.loads(run("sync"))["devices"][0]
assert got["error"] and got["home"] == there, got
print("chat-device: ok")
