#!/usr/bin/env python3
"""Validates every patch_file diff inside the v2 eval fixtures against the
production UnifiedDiff contract (mirrors parse() + apply() matching):
1. hunk declared counts MUST equal the body line counts (fail-closed);
2. the old-side block MUST exist verbatim in the seeded file (content match);
3. the computed new-side block replaces it -> expectation sanity print.
"""
import json, glob, sys, os, re

def split_lines(s):
    if not s:
        return [], False
    if s.endswith("\n"):
        return s[:-1].split("\n"), True
    return s.split("\n"), False

def parse_diff(diff):
    header = re.compile(r"^@@ -(\d+)(?:,(\d+))?\s+\+(\d+)(?:,(\d+))?\s+@@")
    hunks = []
    cur = None
    raw_lines = diff.split("\n")
    artifact = len(raw_lines) - 1 if diff.endswith("\n") else -1
    for i, raw in enumerate(raw_lines):
        if i == artifact:
            continue
        line = raw.rstrip("\r")
        m = header.match(line)
        if m:
            if cur:
                hunks.append(cur)
            cur = {
                "oldStart": int(m.group(1)),
                "oldCount": int(m.group(2) or 1),
                "newCount": int(m.group(4) or 1),
                "old": [], "new": [],
            }
            continue
        if cur is None:
            continue
        if line.startswith("--- ") or line.startswith("+++ "):
            return None, "multi-file patch"
        if line.startswith(" "):
            cur["old"].append(raw[1:]); cur["new"].append(raw[1:])
        elif line.startswith("-"):
            cur["old"].append(raw[1:])
        elif line.startswith("+"):
            cur["new"].append(raw[1:])
        elif line == "":
            cur["old"].append(""); cur["new"].append("")
        elif line.startswith("\\"):
            pass
        else:
            return None, f"malformed hunk line: {line[:40]}"
    if cur:
        hunks.append(cur)
    return hunks, None

def apply_diff(original, diff):
    lines, trailing = split_lines(original)
    hunks, err = parse_diff(diff)
    if err:
        return None, err
    delta = 0
    for idx, h in enumerate(hunks):
        if len(h["old"]) != h["oldCount"] or len(h["new"]) != h["newCount"]:
            return None, (f"hunk #{idx+1} declares -{h['oldCount']},+{h['newCount']} "
                          f"but contains {len(h['old'])},{len(h['new'])}")
        # content match anywhere
        old = h["old"]
        pos = -1
        for cand in range(len(lines) - len(old) + 1):
            if lines[cand:cand+len(old)] == old:
                pos = cand
                break
        if pos < 0:
            return None, f"hunk #{idx+1}: old block not found in file: {old[:2]}"
        lines = lines[:pos] + h["new"] + lines[pos+len(old):]
        delta += len(h["new"]) - len(old)
    return "\n".join(lines) + ("\n" if trailing else ""), None

failures = 0
checked = 0
for f in sorted(glob.glob("eval/tasks/*.json")):
    d = json.load(open(f, encoding="utf-8"))
    # simulate: seed -> apply every patch to its file -> final state map
    state = dict(d.get("seed", {}))
    plan_has_patch = False
    for step in json.loads(d["transcript"]["plan"]):
        if step.get("tool") == "patch_file":
            plan_has_patch = True
            checked += 1
            path = step["args"]["path"]
            diff = step["args"]["diff"]
            seed = state.get(path)
            if seed is None:
                print(f"FAIL {d['id']}: seed missing {path}"); failures += 1; continue
            result, err = apply_diff(seed, diff)
            if err:
                print(f"FAIL {d['id']}: {err}"); failures += 1; continue
            state[path] = result
        elif step.get("tool") == "write_file":
            state[step["args"]["path"]] = step["args"]["content"]
    if not plan_has_patch:
        continue
    # expectation checks against the FINAL state of the expectation's path
    epath = d["expectation"].get("path")
    final = state.get(epath)
    if final is None and d["expectation"]["type"] in ("final_file", "final_file_contains"):
        print(f"FAIL {d['id']}: expected file {epath} absent from final state"); failures += 1
        continue
    if d["expectation"]["type"] == "final_file":
        if d["expectation"].get("content") != final:
            print(f"FAIL {d['id']}: final_file exact-content mismatch"); failures += 1
    for needle in d["expectation"].get("contains", []):
        if final is None or needle not in final:
            print(f"FAIL {d['id']}: needle {needle!r} not in final {epath}"); failures += 1
print(f"checked {checked} patch_file steps, failures: {failures}")
sys.exit(1 if failures else 0)
