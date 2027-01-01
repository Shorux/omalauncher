#!/usr/bin/env python3
# The fork's check before a commit (.githooks/pre-commit; git config core.hooksPath .githooks), for what only a
# CI build would find otherwise, half an hour later: two strings of one name in one values folder, two vals or vars
# of one name in one block of a staged Kotlin file, and chat-device.py's own test when it or the test is staged.
# Staged content is read, not the working tree's. "--all" checks every Kotlin file instead of the staged ones.
import os, re, subprocess, sys

top = subprocess.run(["git", "rev-parse", "--show-toplevel"], capture_output=True, text=True).stdout.strip()
os.chdir(top)
everything = "--all" in sys.argv
staged = subprocess.run(["git", "diff", "--cached", "--name-only", "--diff-filter=ACMR"],
                        capture_output=True, text=True).stdout.split()
errors = []


def read_staged(paths):
    """Every path's staged text from one git process: one for each file took minutes with --all under proot."""
    got = subprocess.run(["git", "cat-file", "--batch"], input="".join(":%s\n" % p for p in paths).encode(),
                         capture_output=True).stdout
    texts, i = {}, 0
    for p in paths:
        end = got.index(b"\n", i)
        head = got[i:end].split()
        i = end + 1
        if len(head) == 3 and head[1] == b"blob":
            size = int(head[2])
            texts[p] = got[i:i + size].decode("utf-8", "replace")
            i += size + 1
    return texts


texts = {}


def staged_text(path):
    if path not in texts:
        texts.update(read_staged([path]))
    return texts[path] if path in texts else open(path, "rb").read().decode("utf-8", "replace")


# Strings: one name once per values folder (all of its files, as the resources merge).
NAME = re.compile(r'<(string|plurals|string-array)\s[^>]*?name="([^"]+)"')
folders = {os.path.dirname(p) for p in staged if re.search(r"/res/values[^/]*/[^/]+\.xml$", p)}
texts.update(read_staged([os.path.join(d, f) for d in folders if os.path.isdir(d) for f in os.listdir(d) if f.endswith(".xml")]))
for folder in sorted(folders):
    seen = {}
    for f in sorted(os.listdir(folder)) if os.path.isdir(folder) else []:
        if not f.endswith(".xml"):
            continue
        path = os.path.join(folder, f)
        text = staged_text(path)
        text = re.sub(r"<!--.*?-->", lambda m: "\n" * m.group().count("\n"), text, flags=re.S)
        for m in NAME.finditer(text):
            key = (m.group(1), m.group(2))
            line = text.count("\n", 0, m.start()) + 1
            if key in seen:
                errors.append("%s:%d: %s \"%s\" is also at %s" % (path, line, key[0], key[1], seen[key]))
            else:
                seen[key] = "%s:%d" % (path, line)


def blank(text):
    """Comments and string and char literals as spaces, lines kept; templates' ${…} kept as code."""
    out, i, n = [], 0, len(text)
    def keep(s):
        out.append(re.sub(r"[^\n]", " ", s))
    while i < n:
        c = text[i]
        if text.startswith("//", i):
            j = text.find("\n", i)
            j = n if j < 0 else j
            keep(text[i:j]); i = j
        elif text.startswith("/*", i):
            depth, j = 1, i + 2
            while j < n and depth:
                if text.startswith("/*", j): depth += 1; j += 2
                elif text.startswith("*/", j): depth -= 1; j += 2
                else: j += 1
            keep(text[i:j]); i = j
        elif c == '"':
            raw = text.startswith('"""', i)
            q = '"""' if raw else '"'
            j = i + len(q)
            out.append(" " * len(q))
            while j < n and not text.startswith(q, j):
                if not raw and text[j] == "\\":
                    keep(text[j:j + 2]); j += 2
                elif text.startswith("${", j):
                    depth, k = 1, j + 2
                    while k < n and depth:
                        if text[k] == '"':  # a string inside: its braces don't count
                            k += 1
                            while k < n and text[k] != '"':
                                k += 2 if text[k] == "\\" else 1
                        else:
                            depth += {"{": 1, "}": -1}.get(text[k], 0)
                        k += 1
                    out.append("  " + blank(text[j + 2:k - 1]) + " "); j = k
                else:
                    keep(text[j]); j += 1
            if raw:
                while text.startswith('""""', j): keep('"'); j += 1
            out.append(" " * len(q)); i = j + len(q)
        elif c == "'":
            m = re.match(r"'(\\.|[^'\\])*'", text[i:])
            j = i + (len(m.group()) if m else 1)
            keep(text[i:j]); i = j
        else:
            out.append(c); i += 1
    return "".join(out)


# Kotlin: a val or var named twice in one block (a function's body, a lambda, a class), as the compiler refuses.
DECL = re.compile(r"(?<![\w.])(?:val|var)\s+([A-Za-z_]\w*)")
kotlin = ([p for p in subprocess.run(["git", "ls-files", "*.kt"], capture_output=True, text=True).stdout.split()]
          if everything else [p for p in staged if p.endswith(".kt")])
texts.update(read_staged(kotlin))
for path in kotlin:
    code = blank(staged_text(path))
    blocks, parens = [{}], [0]
    i = 0
    for m in re.finditer(r"[{}()]|(?<![\w.])(?:val|var)\s+[A-Za-z_]\w*|(?<![\w.])fun\b", code):
        t = m.group()
        if t == "{": blocks.append({}); parens.append(0)
        elif t == "}":
            if len(blocks) > 1: blocks.pop(); parens.pop()
        elif t == "(": parens[-1] += 1
        elif t == ")": parens[-1] = max(0, parens[-1] - 1)
        elif t == "fun": pass
        elif parens[-1] == 0:
            name = DECL.match(t).group(1)
            line = code.count("\n", 0, m.start()) + 1
            # An extension's receiver (val Type.name) isn't its name.
            if code[m.end():m.end() + 1] in (".", "<"):
                continue
            if name in blocks[-1]:
                errors.append("%s:%d: %s is declared again in its block (first at line %d)" % (path, line, name, blocks[-1][name]))
            else:
                blocks[-1][name] = line

# chat-device.py: its test.
if any(p.endswith(("chat-device.py", "chat-device-test.py")) for p in staged):
    test = subprocess.run([sys.executable, "-B", "app/src/shots/python/chat-device-test.py"], capture_output=True, text=True)
    if test.returncode:
        errors.append("chat-device-test.py failed:\n" + (test.stdout + test.stderr)[-2000:])

# Only a reminder: many changes are nothing the user would notice.
NEWS = "app/src/main/assets/fork-news.md"
merging = os.path.exists(subprocess.run(["git", "rev-parse", "--git-path", "MERGE_HEAD"], capture_output=True, text=True).stdout.strip())
if not everything and not merging and NEWS not in staged and any(re.match(r"app/src/(main|foss)/", p) for p in staged):
    print("Заметное человеку изменение? Тогда строкой в %s («Что нового» в настройках, FORK.md)." % NEWS, file=sys.stderr)

if errors:
    print("pre-commit check:\n  " + "\n  ".join(errors), file=sys.stderr)
    print("(git commit --no-verify skips it)", file=sys.stderr)
    sys.exit(1)
