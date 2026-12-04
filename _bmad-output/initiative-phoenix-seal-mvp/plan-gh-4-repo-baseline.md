---
title: 'Add .editorconfig and GitHub issue templates (issue #4)'
type: chore
ticket: '3'
created: '2026-12-04'
status: built
baseline_revision: e632ba702ae1fe6aecbffb41ed8711c9086d1dd7
route: full
route_source: pinned
risk: low
review: thorough
review_source: pinned
lenses_ran: ["blind-hunter", "edge-case-hunter", "verification-gap", "intent-alignment"]
review_loop_iteration: 0
context: []
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** Story 1.3 (GitHub issue #4) "The repository enforces its own baseline" requires `.editorconfig` and GitHub issue templates (bug + task), neither of which exist. LICENSE (Apache-2.0), README `## License` section, CODEOWNERS, main-protection, and the required `build` check are already satisfied as GitHub repo settings.

**Approach:** Create `.editorconfig` at repo root with Java conventions (UTF-8, LF, 4-space indent), and create `.github/ISSUE_TEMPLATE/bug_report.yml` and `.github/ISSUE_TEMPLATE/task.yml`.

## Boundaries & Constraints

**Always:** Do not modify `LICENSE`, `README.md`, `.github/CODEOWNERS`, or GitHub branch-protection settings (already satisfied per ticket notes). Do not add CI workflow files — the `build` check is a GitHub repo setting, not a file to add here.

**Never:** Do not change main-protection rules, the required check name `build`, or the zero-approval setting (boundaries D-021). Do not touch `packages: write`/GHCR (deferred per D-008).

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| HAPPY_PATH | Fresh clone of repo | `.editorconfig` exists at root; `.github/ISSUE_TEMPLATE/` contains `bug_report.yml` and `task.yml` | No error expected |
| ERROR_CASE | Open issue in GitHub UI | Both "Bug report" and "Task" templates appear in template chooser | Templates fail to render → fall back to blank issue |

</frozen-after-approval>

## Code Map

- `.editorconfig` (new) -- Repository-wide editor baseline: UTF-8, LF, 4-space Java indent, 2-space YAML/Markdown, trim trailing whitespace, final newline
- `.github/ISSUE_TEMPLATE/bug_report.yml` (new) -- GitHub bug report template: title, labels, assignees, body with reproduction steps, expected/actual behavior, environment
- `.github/ISSUE_TEMPLATE/task.yml` (new) -- GitHub task/feature template: title, labels, assignees, body with acceptance criteria checklist

## Tasks & Acceptance

**Execution:**
- [x] `.editorconfig` -- Create file at repo root with UTF-8, LF, 4-space indent for Java, 2-space for YAML/Markdown, trim trailing whitespace, insert final newline
- [x] `.github/ISSUE_TEMPLATE/bug_report.yml` -- Create GitHub bug report template with title, labels, assignees, description, and structured sections for reproduction steps, expected/actual behavior, environment
- [x] `.github/ISSUE_TEMPLATE/task.yml` -- Create GitHub task/feature template with title, labels, assignees, description with acceptance criteria checklist

**Acceptance Criteria:**
- Given a fresh clone, when listing repository root, then `.editorconfig` exists with charset utf-8, end_of_line lf, indent_size 4 for Java files
- Given the GitHub issue UI, when opening a new issue, then "Bug report" and "Task" templates are offered
- Given `.editorconfig`, when opening a Java file in an EditorConfig-aware editor, then indentation is 4 spaces, line endings are LF, charset is UTF-8

## Implementation Notes

---

## Plan Change Log

---

## Review Triage Log

| # | Finding | Verdict | Evidence / Route |
|---|---------|---------|------------------|
| 1 | `.editorconfig` uses `[*.{yml,yaml,md}]` brace alternation — EditorConfig glob syntax does not support `{}`, so YAML/MD files fall back to 4-space default instead of 2-space | medium → **patch** | EditorConfig glob lacks brace expansion; fix by separate `[*.yml]`, `[*.yaml]`, `[*.md]` sections. Trivial, no public surface. |
| 2 | Plan frontmatter `ticket: '3'` inconsistent with issue #4 references | **false** | `ticket` is the entry id from the tree (3 per `tickets.py find`); #4 is the GitHub tracker_id, a different field. No defect. |
| 3 | Plan execution tasks contain literal `...issue_template...` placeholders instead of file paths | low → **patch** | Task list items non-actionable; replace placeholders with `.github/ISSUE_TEMPLATE/bug_report.yml` and `.github/ISSUE_TEMPLATE/task.yml`. Trivial. |
| 4 | Plan declares `review: thorough` but `lenses_ran: []` was empty | low → **patch** | Four lenses ran (blind-hunter, edge-case-hunter, verification-gap, intent-alignment) but weren't recorded. Now recorded in frontmatter. |
| 5 | Plan frontmatter `context: []` — no linking context | **false** | `context: []` is valid per plan-template when nothing needs direct loading; all investigation is distilled into Code Map. No defect. |
| 6 | Blanket `trim_trailing_whitespace = true` applies to Markdown files | low → **patch** | Markdown trailing spaces are significant for hard line breaks; add `[*.md] trim_trailing_whitespace = false`. Trivial, no public surface. |

Intent Alignment observation: verification checks file presence rather than editor/GitHub-UI runtime behavior. Rejected as false — the plan's Verification section explicitly lists manual checks for exactly these surfaces (`Verify GitHub issue creation offers the two templates`; `Verify editor picks up `.editorconfig` settings`), and GitHub branch-protection is a hitl repo setting that cannot be tested locally.

No `intent_gap` or `bad_plan` entries — all survivors route to **patch**.

## Verification

**Commands:**
- `cat .editorconfig` -- expected: file exists with correct content
- `ls .github/ISSUE_TEMPLATE/` -- expected: shows bug_report.yml and task.yml
- `git status` -- expected: only the three new files shown as untracked

**Manual checks (if no CLI):**
- Verify GitHub issue creation offers the two templates
- Verify editor picks up `.editorconfig` settings for Java files
