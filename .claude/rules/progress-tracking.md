# Progress tracking

Implementation follows `documents/PLAN.md`. Progress lives in `documents/PROGRESS.md`; deferred issues live in `documents/GAPS.md`.

## After every implementation step

Update `documents/PROGRESS.md` before reporting back to the user:

1. **Checklist** — tick (`- [x]`) each item that is implemented *and* covered by passing tests. Do not tick partial work.
2. **Overview table** — set the phase status:
   - ⬜ not started · 🟡 in progress · ✅ done (all items ticked, `./mvnw test` passes, DoD met, reviewed by the user) · ⛔ blocked
   - Fill the `Commit` column with the `phase-N: ...` commit subject (the hash is found with `git log`; a file can't contain the hash of the commit that adds it).
   - A finished phase waiting for the user's review is `🟡 awaiting review`.
3. **Log** — add one entry at the top of the Log section (newest first), using the template in the file:
   - **Done:** files/classes implemented
   - **Tests:** `./mvnw test` result with pass/fail counts — report failures honestly
   - **Deviations from plan:** anything done differently and why
   - **Issues / open questions:** blockers, new findings
   - **Commit:** `phase-N: ...` and hash (or "not committed")
   Remove the `_No entries yet._` placeholder on the first entry.

## Do not

- Do not tick checkboxes in or rewrite `documents/PLAN.md`. Edit it only when the plan itself must change, keep the edit minimal, and mention it in the Log entry.
- Do not mark a phase ✅ before the user has reviewed it (PLAN §5: stop after each phase).

## Deferred issues

A problem found during implementation that will not be fixed now goes into `documents/GAPS.md` as a new `G<n>` entry (where / problem / fix), and the Log entry references it.
