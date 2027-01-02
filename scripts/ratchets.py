#!/usr/bin/env python3
"""
Fails when a guard test's allowance goes up between two commits (Olli 2027-01-02: loosening a guard is a person's call).

The guard tests list what they let stand: StringKeysTest and CrowFliesTest as `"path" to (N to "why")` entries, each
under its test (or map), NarrowReceiversTest as a `const val NAME = N`. A count may fall freely; a count that rises, or
a new entry in a guard the base already had, fails here unless the PR carries the `ratchet-up` label (CI passes that as --allow).

    scripts/ratchets.py BASE_SHA HEAD_SHA [--allow]
"""
import re
import subprocess
import sys

FILES = [
    "src/test/kotlin/inflation/StringKeysTest.kt",
    "src/test/kotlin/inflation/CrowFliesTest.kt",
    "src/test/kotlin/inflation/NarrowReceiversTest.kt",
]
# The name each allowance sits under: a test (fun `...`), or a map or constant (val NAME).
OWNER = re.compile(r"fun `([^`]+)`|\bval ([A-Z][A-Z0-9_]*)\b")
ENTRY = re.compile(r'"([^"]+)"\s+to\s+\(\s*(\d+)\s+to\b')
CONST = re.compile(r"\bconst val ([A-Z][A-Z0-9_]*)\s*=\s*(\d+)\s*$")


def show(sha, path):
    r = subprocess.run(["git", "show", f"{sha}:{path}"], capture_output=True, text=True)
    return r.stdout if r.returncode == 0 else ""


def allowances(text, path, owners):
    out = {}
    owner = "?"
    for line in text.splitlines():
        t = line.strip()
        if t.startswith("//") or t.startswith("*") or t.startswith("/*"):
            continue
        m = OWNER.search(line)
        if m:
            owner = m.group(1) or m.group(2)
            owners.add((path, owner))
        c = CONST.search(line)
        if c and path.endswith("NarrowReceiversTest.kt"):
            out[(path, c.group(1), "")] = int(c.group(2))
        for e in ENTRY.finditer(line):
            out[(path, owner, e.group(1))] = int(e.group(2))
    return out


def main():
    args = [a for a in sys.argv[1:] if not a.startswith("--")]
    allow = "--allow" in sys.argv
    if len(args) != 2:
        print(__doc__)
        return 2
    base, head = args
    before, after = {}, {}
    had, has = set(), set()
    for f in FILES:
        before.update(allowances(show(base, f), f, had))
        after.update(allowances(show(head, f), f, has))
    # A guard new in this PR starts with what it finds: adding a guard tightens. Only guards the base already had can rise.
    guards = {(f, owner) for f, owner, _ in before}
    fresh = sorted({(f, owner) for f, owner, _ in after} - guards)
    for f, owner in fresh:
        print(f"new guard: {f.rsplit('/', 1)[-1]} {owner}")
    up = [(k, before.get(k, 0), n) for k, n in sorted(after.items()) if n > before.get(k, 0) and (k[0], k[1]) in guards]
    # A guard dropped or renamed would let its counts start over: that too is loosening.
    gone = sorted(guards - has)
    for f, owner in gone:
        print(f"GUARD GONE: {f.rsplit('/', 1)[-1]} {owner}")
    up += [((f, owner, "(whole guard)"), 0, 1) for f, owner in gone]
    down = [(k, n, after.get(k, 0)) for k, n in sorted(before.items()) if after.get(k, 0) < n]
    for (f, owner, what), a, b in down:
        print(f"down: {f.rsplit('/', 1)[-1]} {owner} {what}: {a} -> {b}")
    for (f, owner, what), a, b in up:
        print(f"UP:   {f.rsplit('/', 1)[-1]} {owner} {what}: {a} -> {b}")
    if not after:
        print("no allowances found in the guard tests: has their form changed? Update scripts/ratchets.py.")
        return 1
    if up and not allow:
        print("\nA guard's allowance went up. Fix the code instead (the test's message says how), or, if it must stay,\n"
              "ask Olli to add the ratchet-up label to the PR.")
        return 1
    print(f"{len(after)} allowances checked, {len(up)} up{' (allowed by label)' if up else ''}, {len(down)} down.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
