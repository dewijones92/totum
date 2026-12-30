## What and why

<!-- What this changes and why. Link the todo, ADR or phone report it answers. The title is a Conventional Commit: it becomes the merge commit's subject and a line of the release notes. -->

## How it was checked

<!-- The commands run and what they showed: preflight, detekt, the tests written or changed (a bug fix's test seen red first), the screen looked at for a Compose change. Say what was not checked. -->

## 📸 Evidence

<!-- What is true now, one line each, for CI to prove. The cheapest proof that would catch the mistake is enough. Or one line: No evidence needed: the reason.
- stays-locked (test "part of a test's name"): what should be true
- lock-badge (screenshot): what should be on the screen. The id is the name of the picture: TestShots.take("lock-badge") in Totum's instrumented tests, page.screenshot({ path: 'evidence/lock-badge.png' }) in Aerarium's Playwright tests.
-->

## Seams

<!-- The seams reused and any new one made (CLAUDE.md, Quality bar). -->

## Checklist

- [ ] Docs and ADRs updated in the same change, each row in its own file (ADR 364)
- [ ] Decisions log their reason (`dewidebug`); state strings start with an emoji (ADR 43)
- [ ] Nothing secret or personal, and no file over 5 MB (hard stop 5)
- [ ] `review-pr` reviewed the latest commit, and every finding was fixed or answered
- [ ] Merged after the last merge's release is Latest or its run has ended red, so each release lands (hard stop 3)
