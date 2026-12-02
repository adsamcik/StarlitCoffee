# Tracebox integration

Starlit Coffee uses Tracebox `0.1.0-alpha.9` as its single production logging
and failure-diagnostics backend. The app opts into the managed runtime, native
capture, and reusable Compose diagnostics UI.

## Runtime contract

- `StarlitCoffeeApp.attachBaseContext()` installs Tracebox before ordinary app
  startup with the standard persisted policy. Native capture is enabled when
  the current process has a supported 64-bit ABI.
- The dedicated `:tracebox_handler` process is detected before Starlit Coffee
  starts Mindlayer, database recovery, WorkManager reconciliation, or other app
  services. Tracebox owns that process.
- The app policy records `INFO` and above and enables every applicable source:
  JVM crashes, handled exceptions, ANRs, Android process exits, and native
  crashes. The inert Rust-only control is omitted because Starlit Coffee has no
  Rust participant.
- The native component ships for `arm64-v8a` and `x86_64`. On a 32-bit process,
  managed diagnostics stay available and the inapplicable native capture
  control is omitted.
- A user's disabled or restricted policy is persisted and is not overwritten
  when the app restarts or the diagnostics screen opens.
- Tracebox storage lives in Android's `noBackupFilesDir`, so diagnostic records,
  policy state, and staged packages are excluded from cloud backup and
  device-to-device transfer.

## Logging and privacy

Production call sites use `Tracebox.log` directly. Templates contain only
static application text. Runtime values are passed as parameters so Tracebox
classifies them before durable storage or optional Logcat mirroring:

- numbers, booleans, characters, and enums are public by default;
- strings and unknown domain objects are PII and redacted by default; and
- throwable overloads preserve bounded stack identity without persisting the
  exception message.

Photo-scan lifecycle and AI pass records use the same Tracebox capture, deletion,
and reviewed export controls. Lifecycle events include queue/start, stages,
partial results, terminal outcomes, replay, retry, review, background, save, and
discard. They carry counts, timings, closed outcome/failure enums, and numeric
keys derived only from validated session/generation/work UUIDs. Coroutine context
keeps concurrent scans' AI passes correlated without mutable global state.

AI success means the response was parsed and yielded usable fields. Valid empty
responses use `NO_RESULT`; malformed responses use `ERROR` with `INVALID_RESPONSE`.
Known numeric Mindlayer error codes, allowlisted model-readiness codes, and closed connection/model/timeout reasons
remain public in support packages. Prompts, output, exception text, coffee names,
and image paths remain excluded or redacted. Disabled capture fences delayed
completions; deletion also retires already approved support-package bytes.

### Recognition troubleshooting

- `Scan step` records carry monotonic elapsed milliseconds and closed outcomes
  for photo decode, alignment, enhancement, OCR passes and provider attempts,
  OCR region refinement, barcode and QR boundaries, field extraction, vision
  cropping, and app-side model attempts. OCR records identify the one-based photo
  ordinal and original, aligned, or enhanced pass. Counts describe the size of
  a result. Nested provider and crop timings are part of the outer pass time.
  Model attempt time includes the app admission gate. Cache and skip records
  have zero duration and do not imply that inference ran.
- `AI request` milestones share a numeric sequence and the scan correlation
  keys. `SUBMITTED` to `SLOT_ACQUIRED` measures the wait for the inference lock.
  `SDK_STARTED` to `HANDLE_READY` measures SDK session setup. `RESPONSE_READY`
  means the SDK returned a response before app validation. `CALLER_CANCELLED`
  marks the app stopping its wait, and `TEARDOWN_FINISHED` marks the end of
  request cleanup before the lock is released. A request cancelled in the queue has no SDK start.
- `Scan field` records follow allowed field IDs from caption candidates through
  OCR resolution, model parsing and grounding, final selection, draft merging,
  and review. Parse outcomes distinguish omitted fields, model abstentions,
  malformed entries, and absent required evidence.
  At `OCR_PASS`, `NO_CAPTIONED_CANDIDATE` only describes the caption reader.
  A later OCR resolution can still find a title from layout.
  For a missing name, read the OCR pass counts, the OCR resolution, the model
  outcome and any name rejection reason, and the final or draft decision in
  order. `REVIEW / MANUAL_ENTRY` means a persisted edit filled a blank field.
  `EDITED`, `ACCEPTED`, `REJECTED`, and `CLEARED` describe review actions.
  Per-field `SAVED` is emitted for new-bag drafts. Rescans choose inventory
  changes separately and retain the lifecycle save event. Compare results with
  annotated test cases to measure extraction accuracy.
- Join records using the session, generation, and work keys. Correlation is
  local to the scan. Retained-result replay keeps its lifecycle receipt. The
  field merge trail covers normal durable result delivery. Use Mindlayer
  service diagnostics for native engine initialization, backend and inference
  internals.

The existing `BagLiveScanSaveTest` accepts
`-e starlit.live.save.tracebox true` alongside its existing `-e starlit.live.save ocr`
or authorized `mindlayer` mode on a disposable `.scanvalidation` build.
It appends a bounded `stage_capture` record to the local JSONL receipt with the
scan and save timings. This opt-in, in-memory test capture records only typed
stage events for that session and reports dropped entries and pending cleanup. The separate
`tracebox_scan_diagnostics` record reads the policy-controlled local history,
filters to the test scan and approved templates, and reports
`unavailable`, `query_failed`, `no_matching_events`, or `captured` plus
`queryLimitReached`. The test leaves capture settings and export unchanged.

The legacy debug scan-history viewer is retained, but the current photo workflow
does not populate its independent preference ring. AI pass preferences have been
removed and are purged on startup and through Diagnostics delete-all. New scan
telemetry is retained only by Tracebox.

## User experience

Settings → Support & privacy → Diagnostics opens the embedded Tracebox screen.
The default path is one reviewed Android share action. Before any package can
leave the device, Tracebox finalizes the exact deterministic bytes and shows its
disclosure for approval. Android Files can save the approved bytes even if
Android recreates the screen while the picker is open. Receiving apps can query
the attachment name and byte size. Users can also delete all Tracebox data or
expand advanced runtime controls. Starlit Coffee does not configure an uploader,
endpoint, retry worker, or automatic transport.

## Build contract

The app declares `tracebox`, `tracebox-native`, and `tracebox-ui-compose` from
the Tracebox GitHub Packages repository. Core-library desugaring with
`desugar_jdk_libs_nio` is required for Tracebox's Java NIO use on supported
Android versions. `mavenLocal()` remains available for coordinated local
Tracebox development.

## Verification

The integration is guarded by unit tests for handler-process isolation and the
default capture policy, plus an architecture test that rejects any return of
`android.util.Log` production calls. Normal debug compilation, unit tests,
Detekt, lint, manifest inspection, and APK assembly exercise the dependency and
manifest merge, including the private handler service and Tracebox export
components.
