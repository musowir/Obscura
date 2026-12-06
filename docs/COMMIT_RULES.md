# Obscura Strict Commit Policy

Every commit in this repository is machine-checked by local Git hooks ([.githooks/](../.githooks/)) and CI ([.github/workflows/ci.yml](../.github/workflows/ci.yml)) via [tools/validate_commit.sh](../tools/validate_commit.sh). Commits that fail any rule are rejected automatically.

---

## 1. Commit Message Structure

Every commit MUST follow this exact layout:

```text
<type>(<scope>): <imperative lowercase summary>

<Concise explanation of why and what changed, wrapped at <= 72 chars.>

Task: <TASK-ID>
Security-Impact: <None|Low|Medium|High|Critical>
Verified-By: <commands, test suites, or freeze snapshot verified>
```

---

## 2. Header Rules (Line 1)

1. **Format**: `<type>(<scope>): <summary>` — both `<type>` and `<scope>` are mandatory. Multi-comma scopes are prohibited; pick the single primary module scope.
2. **Length**: Header MUST be between **15 and 72 characters** inclusive.
3. **Allowed `<type>` values** (exhaustive):
   - `feat`: New user-facing or platform capability
   - `fix`: Defect fix
   - `sec`: Security control, cryptography, keystore, session, or exposure hardening
   - `perf`: Memory, streaming I/O, latency, or resource optimization
   - `refactor`: Structural code reorganization with no behavioral change
   - `test`: Adding or extending unit, instrumentation, or fuzz tests
   - `docs`: Documentation changes only
   - `build`: Gradle toolchain, SDK targets, R8/ProGuard rules, or dependency updates
   - `ci`: CI workflows, commit policy scripts, Git hooks, or audit tooling
   - `chore`: Repository hygiene, asset pruning, or release snapshots
4. **Allowed `<scope>` values** (exhaustive):
   `crypto`, `keystore`, `session`, `vault`, `catalog`, `blobs`, `backup`, `import`, `exif`, `camera`, `editor`, `viewer`, `lock`, `gallery`, `albums`, `search`, `settings`, `ui`, `nav`, `theme`, `disguise`, `intruder`, `strings`, `build`, `deps`, `ci`, `docs`, `repo`, `audit`
5. **Subject grammar**:
   - MUST begin with a **lowercase ASCII letter** `[a-z]` and have at least 10 characters.
   - MUST use **imperative mood** (e.g. `add`, `fix`, `bind`, `enforce`, `stream`, `remove`, `harden`). Past-tense or gerund first verbs (`added`, `fixing`, `removed`, `updated`, `implemented`, etc.) are rejected.
   - MUST NOT end with `.`, `!`, `?`, or `;`.
   - MUST NOT contain vague placeholder words (`wip`, `temp`, `misc`, `stuff`, `things`, `asdf`).
   - MUST NOT use auto-generated prefixes (`fixup!`, `squash!`, `Merge `, `Revert `).

---

## 3. Body & Content Rules

1. **Line 2 MUST be blank**.
2. **Mandatory explanatory body**: Provide at least one non-empty line explaining *why* and *what* changed (`>= 15` characters).
3. **Line wrapping**: Body lines MUST be `<= 72` characters (lines containing URLs or backtick file/command paths may exceed if unbreakable).
4. **Evidence & Honesty Policy**:
   - Prohibited overclaims anywhere in commits: `bug free`, `bug-free`, `100% secure`, `unbreakable`, `military grade`, `military-grade`.
   - Never fabricate test runs. Cite only commands/tests actually run on the change.

---

## 4. Mandatory Trailers (Bottom Block)

All three trailers MUST appear in this exact order as the final contiguous trailer block:

1. `Task: <ID>` — Uppercase task identifier matching `^Task: ([A-Z][A-Z0-9-]{1,24}|HOTFIX-[0-9]{1,4})$` (e.g. `A1`, `P1-4`, `SPRINT-B`, `HOTFIX-1`, `GOV-1`).
2. `Security-Impact: <Level>` — Exactly one of `None`, `Low`, `Medium`, `High`, `Critical`.
3. `Verified-By: <Evidence>` — Concrete verification statement (`>= 8` characters). Placeholders (`none`, `n/a`, `tbd`, `todo`, `skipped`, `unknown`) are rejected.

---

## 5. Pre-Commit, Pre-Push & CI Guardrails

- **`.githooks/pre-commit`**: Blocks accidental staging of `*.apk`, `*.aab`, `*.jks`, `*.keystore`, `*.p12`, `.env*`, unencrypted database dumps (`*.db` outside test fixtures), or `android.permission.INTERNET` in app manifests.
- **`.githooks/commit-msg`**: Runs `bash tools/validate_commit.sh <msg-file>` on every local commit.
- **`.githooks/pre-push`**: Validates every commit in the pushed range via `bash tools/validate_commit.sh --range` before sending refs to a remote.
- **CI (`.github/workflows/ci.yml`)**: Checks all commits with `bash tools/validate_commit.sh --all`.

### Installing Hooks Locally

```bash
bash tools/install_hooks.sh
```
