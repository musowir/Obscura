#!/usr/bin/env bash
set -euo pipefail

# Strict Obscura commit policy validator (enforced by .githooks/commit-msg, pre-push, and CI).

python3 - "$@" <<'PYEOF'
import re
import subprocess
import sys

ALLOWED_TYPES = {
    "feat", "fix", "sec", "perf", "refactor", "test", "docs", "build", "ci", "chore"
}
ALLOWED_SCOPES = {
    "crypto", "keystore", "session", "vault", "catalog", "blobs", "backup",
    "import", "exif", "camera", "editor", "viewer", "lock", "gallery", "albums",
    "search", "settings", "ui", "nav", "theme", "disguise", "intruder", "strings",
    "build", "deps", "ci", "docs", "repo", "audit"
}
NON_IMPERATIVE_VERBS = {
    "added", "adding", "fixed", "fixing", "removed", "removing", "updated",
    "updating", "implemented", "implementing", "changed", "changing",
    "refactored", "refactoring", "improved", "improving", "created", "creating",
    "moves", "adds", "fixes", "removes", "updates"
}
VAGUE_WORDS_RE = re.compile(r"\b(wip|temp|misc|stuff|things|asdf|testing123)\b", re.IGNORECASE)
FORBIDDEN_PHRASES = [
    "bug free", "bug-free", "100% secure", "unbreakable",
    "military grade", "military-grade"
]
PLACEHOLDER_VERIFIED = {"none", "n/a", "na", "tbd", "todo", "skipped", "unknown", "nil"}
HEADER_RE = re.compile(r"^([a-z]+)\(([a-z0-9-]+)\): ([a-z][a-zA-Z0-9 ,/'+:_.\-]{8,})$")
TASK_RE = re.compile(r"^Task: ([A-Z][A-Z0-9-]{1,24}|HOTFIX-[0-9]{1,4})$")
SEC_RE = re.compile(r"^Security-Impact: (None|Low|Medium|High|Critical)$")


def strip_git_comments(raw: str) -> str:
    lines = raw.splitlines()
    out = []
    for ln in lines:
        if ln.startswith("# ------------------------ >8 ------------------------"):
            break
        if ln.startswith("#"):
            continue
        out.append(ln)
    return "\n".join(out)


def validate_commit_message(raw_msg: str, label: str, from_file: bool = False) -> list[str]:
    errors = []
    cleaned = strip_git_comments(raw_msg) if from_file else raw_msg
    lines = cleaned.splitlines()
    while lines and lines[-1] == "":
        lines.pop()

    if len(lines) < 6:
        errors.append(f"[{label}] Commit message must include header, blank line, body, blank line, and 3 trailers.")
        return errors

    header = lines[0]
    if header.startswith(("fixup!", "squash!", "Merge ", "Revert ")):
        errors.append(f"[{label}] Fixup, squash, merge, or revert auto-headers are prohibited: '{header}'")
        return errors

    if not (15 <= len(header) <= 72):
        errors.append(f"[{label}] Header length must be 15..72 chars (got {len(header)}): '{header}'")

    m = HEADER_RE.match(header)
    if not m:
        errors.append(f"[{label}] Header must match '<type>(<scope>): <lowercase imperative summary>': '{header}'")
    else:
        typ, scope, subj = m.groups()
        if typ not in ALLOWED_TYPES:
            errors.append(f"[{label}] Unsupported type '{typ}'. Allowed: {sorted(ALLOWED_TYPES)}")
        if scope not in ALLOWED_SCOPES:
            errors.append(f"[{label}] Unsupported scope '{scope}'. Allowed: {sorted(ALLOWED_SCOPES)}")
        if subj.endswith((".", "!", "?", ";")):
            errors.append(f"[{label}] Header summary must not end with trailing punctuation: '{subj}'")
        first_word = subj.split()[0].lower()
        if first_word in NON_IMPERATIVE_VERBS:
            errors.append(f"[{label}] Header summary must start with imperative verb (not '{first_word}'): '{header}'")
        if VAGUE_WORDS_RE.search(header):
            errors.append(f"[{label}] Header contains banned vague token: '{header}'")

    if lines[1] != "":
        errors.append(f"[{label}] Line 2 must be blank separating header and body.")

    low_all = "\n".join(lines).lower()
    for phrase in FORBIDDEN_PHRASES:
        if phrase in low_all:
            errors.append(f"[{label}] Prohibited claim phrase '{phrase}' found in commit message.")

    if len(lines) < 5:
        errors.append(f"[{label}] Missing required trailer block.")
        return errors

    t_task, t_sec, t_ver = lines[-3], lines[-2], lines[-1]
    if not TASK_RE.match(t_task):
        errors.append(f"[{label}] 3rd-last line must be valid 'Task: <ID>' (got '{t_task}')")
    if not SEC_RE.match(t_sec):
        errors.append(f"[{label}] 2nd-last line must be 'Security-Impact: None|Low|Medium|High|Critical' (got '{t_sec}')")
    if not t_ver.startswith("Verified-By: "):
        errors.append(f"[{label}] Final line must be 'Verified-By: <evidence>' (got '{t_ver}')")
    else:
        ver_val = t_ver[len("Verified-By: "):].strip()
        if len(ver_val) < 8 or ver_val.lower() in PLACEHOLDER_VERIFIED:
            errors.append(f"[{label}] Verified-By value must state real verification (>=8 chars, got '{ver_val}')")

    if len(lines) < 6 or lines[-4] != "":
        errors.append(f"[{label}] A blank line must separate the body from the trailer block.")

    body_lines = lines[2:-4]
    non_empty_body = [b for b in body_lines if b.strip()]
    if not non_empty_body or sum(len(b.strip()) for b in non_empty_body) < 15:
        errors.append(f"[{label}] Body must include a meaningful explanation (>= 15 characters).")
    for idx, b in enumerate(body_lines, start=3):
        if len(b) > 72 and "http://" not in b and "https://" not in b and "`" not in b:
            errors.append(f"[{label}] Body line {idx} exceeds 72 chars ({len(b)}): '{b}'")

    return errors


def check_rev_list(rev_args: list[str]) -> int:
    revs = subprocess.check_output(["git", "rev-list", *rev_args]).decode().splitlines()
    if not revs:
        print("[validate_commit] No commits found in target range.")
        return 0
    all_errors = []
    for rev in revs:
        msg = subprocess.check_output(["git", "show", "-s", "--format=%B", rev]).decode()
        errs = validate_commit_message(msg, rev[:7], from_file=False)
        all_errors.extend(errs)
    if all_errors:
        for e in all_errors:
            print(f"ERROR: {e}", file=sys.stderr)
        print(f"[validate_commit] FAILED across {len(revs)} commit(s) with {len(all_errors)} violation(s).", file=sys.stderr)
        return 1
    print(f"[validate_commit] PASSED: All {len(revs)} commit(s) comply with docs/COMMIT_RULES.md.")
    return 0


def main() -> int:
    args = sys.argv[1:]
    if not args:
        print("Usage: validate_commit.sh <commit-msg-file> | --all | --range <revspec>", file=sys.stderr)
        return 2
    if args[0] == "--all":
        return check_rev_list(["--all"])
    if args[0] == "--range":
        if len(args) < 2:
            print("Missing revspec after --range", file=sys.stderr)
            return 2
        return check_rev_list(args[1:])
    with open(args[0], "r", encoding="utf-8") as fh:
        raw = fh.read()
    errs = validate_commit_message(raw, args[0], from_file=True)
    if errs:
        for e in errs:
            print(f"ERROR: {e}", file=sys.stderr)
        print("[validate_commit] Commit rejected. Follow docs/COMMIT_RULES.md.", file=sys.stderr)
        return 1
    return 0


sys.exit(main())
PYEOF
