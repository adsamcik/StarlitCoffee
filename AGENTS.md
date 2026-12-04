# Starlit Coffee product and engineering constitution

These instructions apply throughout the repository. They set the standard for
product decisions, design, implementation, verification, and release. Use the
linked contracts and owning code for details. A proposal, research entry,
prototype, or candidate asset is evidence of work in progress. Check the routed
implementation, packaged resources, and applicable gates before claiming that
a capability is available.

## Intentional simplicity

Starlit Coffee makes brewing excellent coffee feel natural, approachable, and
enjoyable. Bring the craftsmanship associated with Apple at its best to a
distinctly native Android app through thoughtful defaults, immediate
understanding, visual refinement, and reliable behavior. A person should be
able to brew successfully without configuring the app or studying terminology.
An experienced brewer should be able to make meaningful choices in the same
workflow without making everyone else learn those choices.

- **Protect the core journey.** Put the current quantity, physical action, or
  decision first. Optimize the time and effort to complete the whole task,
  including corrections and interruptions. Prioritize everyday brewing,
  easy capture, and useful records over dashboards, setup, and statistics.
- **Give every element a job.** Retain content that supports orientation,
  recognition, a decision, action, or feedback. Remove repeated quantities,
  redundant labels and framing, and decorative material that competes for
  attention. Keep enough context to understand a choice and recover from it.
- **Keep one coherent product model.** Use shared entry points, language, and
  interaction rules when the user's intent is the same. Put deeper controls
  near their consequence, offer read-ahead and Help in context, and preserve
  the person's place on return. Keep preparation, live work, and history
  intelligible as parts of one journey.
- **Absorb complexity through defaults and safe inference.** Use compatibility
  rules, remembered intent, and context when evidence is strong. Make
  consequential inferred choices visible, editable, and reversible. Keep
  independent states independent. Make failure states actionable and preserve
  work during validation, retries, permission changes, and interruptions.
- **Make polish functional.** Aim for fast feedback, stable layout, clear
  hierarchy, readable typography, accessible controls, truthful status, and
  orderly recovery in the same pass as the feature.

### Decision hierarchy

1. Improve existing behavior.
2. Choose a better default.
3. Infer behavior safely from context.
4. Provide a relevant contextual action.
5. Expose an advanced control.
6. Add a permanent setting.
7. Introduce a new workflow or mode.

Each step toward more complexity needs stronger justification. For a proposed
addition, record the concrete problem, affected users, frequency, and
observable benefit. Explain the chosen default, how the person finds and
recovers from the feature, the effect on the default journey and accessibility,
engineering and performance costs, and what evidence would warrant simplifying
or removing it. Keep the record proportional. A permanent setting needs a
meaningful, recurring choice the app cannot make reliably. Keep diagnostics
and provider internals out of the ordinary journey.

Identify meaningful misalignments outside the request and propose the smallest
coherent change with its tradeoffs and verification. Obtain explicit permission
before making that out-of-scope change. Directly necessary edits and already
authorized refactors can proceed within the approved task.

## Brewing, from preparation to the cup

Use the existing Brew entry points and shared progression wherever they fit
the person's intent. Lead with a sensible recipe and compatible equipment.
Make the next useful adjustment easy to find. Keep recipe reading available
without starting or advancing a session. In a live brew, put the current
action, target, time, and observable completion cue in order of practical
importance. Keep safety and required equipment states visible. Use action
labels that describe what the person is confirming. Let them return from
Help or read-ahead directly to the live stage.

### Recipe and calculation integrity

- Tie each exact recipe to its primary source and safety-sensitive steps to
  the applicable manufacturer or primary evidence for that equipment and
  variant. Source factual brewing technique and science claims. Keep evidence
  alongside the implementation and document adaptations, assumptions, and
  unresolved conflicting evidence. Describe app-authored defaults as starting
  points. Preserve qualifiers and optionality. An editorially reviewed guide
  alone cannot clear a runtime release gate.
- Carry the recipe's exact quantities, units, ratio basis, timer origin,
  temperature, equipment state, order, and completion semantics through
  calculation, setup, the live guide, notifications where applicable, and
  records. Distinguish dose, per-pour and cumulative brew water, and target,
  estimated, and measured beverage yield. Preserve mass and volume semantics,
  and document any conversion assumption. Round for display without
  distorting executable totals or inventing precision. Scale only where the
  recipe and equipment support it, including capacity and stage quantities.
- Keep required recipe steps, optional adjustments, personal preferences,
  starting recommendations, and observed results distinguishable in both the
  data and the UI. A drawdown time range can orient the brewer while a visible
  physical condition determines completion. Present unsupported combinations
  and uncertain observations honestly. Claims about extraction, taste, or
  measured yield require evidence appropriate to the claim.
- Use deterministic, testable domain calculations and typed targets. Preserve
  the exact recipe gates for factual or hardware blockers, executable stages,
  active-locale approval, required illustrations, and independent visual and
  safety review where required. Keep gated variants out of eligible start
  paths until their evidence clears the gates.

See the [brewing taxonomy](docs/brewing/taxonomy.md), [method guides and
evidence](docs/brewing/research/2026-10-02-method-guides/README.md), and [exact
recipe stage matrix](docs/brewing/p1-exact-stage-matrix.md).

### Durable sessions and honest timing

- Keep the validated stage plan and durable session as the execution authority.
  Preserve an active session's recipe snapshot across catalog changes. Give
  every stage one explicit completion trigger and keep reference targets
  separate. Advance a required physical action only on the relevant
  observation or confirmation. Keep guidance preferences and animations
  independent of execution.
- Use the session's monotonic elapsed clock while running and reconcile durable
  timestamps on restoration. Define the timer origin, pause semantics, and
  effects of clock changes, process death, and reboot when those paths are
  affected. Preserve the current step and completed work through interruption.
  For external timers, show the action or reference without inventing progress.
- Keep notifications, haptics, picture-in-picture, and other displays derived
  from the same session state. Long waits use persisted deadlines and
  appropriate background scheduling. Treat background delivery as best effort,
  reconcile expired deadlines on return, and distinguish elapsed waiting time
  from a confirmed physical result. Persist consequential transitions before
  triggering retryable effects. Repeated completion, cancellation, or
  restoration must preserve consistent logs, alerts, and inventory.

See [the stage and timer ADR](docs/adr/0002-stage-session-and-timer-engine.md)
and [the guidance and visual assets ADR](docs/adr/0003-guidance-and-visual-assets.md).
The timer ADR describes the original scheduling choice. The current
[Android scheduler](app/src/main/java/com/adsamcik/starlitcoffee/data/work/AlarmBrewSessionScheduler.kt)
uses exact alarms when permitted, inexact alarms otherwise, and WorkManager
as an independent recovery prompt.
Follow Android's [scheduling guidance](https://developer.android.com/develop/background-work/services/alarms)
when choosing how a reminder is delivered.

## Native Android design in every journey

**Material 3 Expressive and physics-based interaction motion are mandatory.**
Use the existing Compose theme, semantic colors, expressive typography, shape
system, and shared controls. Prefer native components that fit the task. Use
contrast, alignment, and precise spacing to emphasize what matters. Keep
related names, values, and units together. Support light, dark, and dynamic
color, including the app palette on Android versions without dynamic color.

Use theme springs for interactive changes in position, size, or shape. Make
transitions responsive and interruptible, preserve spatial continuity, and
keep actions and critical values stable while content moves. Motion should
explain stage progression, state changes, or the effect of an action. Honor
system motion settings with an equivalent stable presentation. Use the brew
clock for time and the approved bloom animation for timed bloom progress.
Artwork, simulated pours, and spring progress must never imply a scale reading,
observed flow, or finished brew. Keep the established bloom identity and
minimal layout.

Prefer accurate illustrations, diagrams, quantities, and purposeful animation
over long instructions. Give each instructional visual one clear physical
action or state. Check equipment geometry, filter and valve position, liquid
level and flow, hand placement, and safe handling against the recipe. Keep
critical quantities, units, conditions, and warnings in localized text and
provide meaningful accessibility semantics. Move optional explanation to
Help or read-ahead. Follow the approved production art and asset-admission
rules. Treat dated explorations and rejected artwork according to their status.

Design for narrow and short windows, adaptive layouts, enlarged text, long
translations, keyboard and system insets, and content scrolling around
reachable controls. Provide 48 dp-class touch targets, legible contrast,
logical focus order, accessible names and states, and an explicit alternative
to gesture-only actions. Preserve draft, focus, selection, and scroll context
where they matter. During timed work, keep the main quantity and action
reachable and avoid per-tick accessibility announcements. Pair visual
changes with meaningful labels or other accessible cues.

### Icon artwork workflow

All icon artwork edits must go through the full image-generator flow. Edit or
generate the raster artwork, preserve the original output and exact prompt,
mechanically trace its contours, import those paths unchanged, and review
small-size light/dark and native rendering. Do not redraw or adjust SVG or
Android path coordinates by hand. Make visual corrections in the image
generator and repeat tracing. For vessel icons, use
[the import tool](tools/import_approved_vessel_vectors.py) and
[the vessel provenance](docs/brewing/design/2026-10-02-visual-guides/assets/cup-icons/generated-consistency-20261006/).
Follow the separate [instruction asset production workflow](docs/brewing/asset-production.md)
for instructional illustrations, including source and prompt records,
mechanics, mobile-scale and accessibility review, and catalogue admission.

Follow the platform guidance for [Material 3 in Compose](https://developer.android.com/develop/ui/compose/designsystems/material3).

## Coffee inventory, records, and recognition

Make the normal journey scan the bag, review useful details, and save. Keep
camera capture, photo import, and manual entry easy to reach. Open editable
review promptly. Reveal extra fields and evidence in context and prioritize
the details that identify the coffee or help the person brew it. Preserve
edits and review context during retry or permission loss. Save only when the
user acts, and make success or recovery clear.

### Inventory and memory

- Distinguish the coffee identity and the individual physical pack. Use
  barcodes and matching as evidence for selection and reuse while allowing
  separate packs of the same coffee. Preserve roast and opened dates,
  quantities, usage, brew history, and corrections with their proper owner.
- Keep consumption deterministic in grams. Preserve the distinction between
  unknown, zero, and positive remaining amounts. Use the existing usage and
  logging contracts for consistent, auditable updates and undo. Protect
  against duplicate consumption on retry, restoration, or repeat submission.
  A review draft, canceled brew, or unconfirmed suggestion cannot spend stock.
- Keep brew records useful for remembering and repeating a brew. Preserve
  recipe context and the distinction between planned and observed values.
  Reuse grind memory only in a compatible coffee, grinder, brewer, and
  relevant equipment context. Keep a remembered user setting distinct from
  a sourced starting recommendation. Preserve the grinder's actual notation
  and variant. Keep editing and clearing available without silently rewriting
  unrelated history.

See [brewing sets](docs/brewing-sets.md), [grinder evidence](docs/grinder-support.md),
and the inventory, usage, grind memory, and brew log repositories.

### Recognition and optional intelligence

- Use bundled OCR and deterministic image, layout, and field processing as the
  baseline. Keep normalization, calculations, validation, and save or
  workflow decisions deterministic. Require relevant recorded evidence for
  every recognition candidate and preserve its field provenance. Verify field
  roles before proposing exact facts such as product name, net weight, roast
  date, or caffeine status. Leave fields empty when supporting evidence is absent.
  Surface ambiguous or conflicting readings only as reviewable suggestions.
- Preserve the user-owned scan draft and its exact session and generation
  ownership. Fill only eligible untouched empty fields. Keep uncertain and
  conflicting candidates out of the saved value until accepted. Honor focus,
  corrections, explicit clears, and rejected readings. Fence stale,
  canceled, or late results at merge and delivery. Save and discard are
  terminal. Restoring a draft must preserve edits and recoverable evidence
  without reviving a closed draft or duplicating a save. Keep originals and
  provenance under the applicable private storage, retention, and discard
  rules.
- Add AI only for a bounded job with a demonstrated benefit over a better
  default, deterministic processing, or a simpler recognition pass. Use
  typed, validated results, explicit resource and latency bounds, cancellation,
  and a user-owned review before a consequential change. Give the standard
  journey the same useful entry, correction, and save paths regardless of
  which provider is available.
- AI integrations require at least 8 GB of kernel-reported device RAM
  (8,000,000,000 bytes). This is a hard support floor for production, debug,
  and validation. Block AI setup and inference below the floor or when the
  capacity cannot be verified. Preserve bundled OCR and manual review.
- Mindlayer is optional on-device enrichment. Respect its consent, client
  signing, capability, readiness, and revocation contracts. Handle unavailable,
  unapproved, unready, timed-out, or resource-constrained service states with
  the bundled baseline and a complete manual path. Surface only the state or
  action the user needs. Keep OCR, provider and model selection, and runtime
  configuration out of ordinary capture and review. Preserve contextual
  consent when the user chooses optional assistance. Obtain explicit
  authorization for new off-device processing or disclosure.

See the [user-owned draft ADR](docs/adr/0004-user-owned-label-recognition-drafts.md)
and [ground-truth guidelines](docs/ground-truth-guidelines.md).

## Engineering, localization, and privacy

- Work with the pinned Kotlin, Compose, Android toolchain and SDK support,
  dependency catalog, and Gradle wrapper. Preserve current app module and
  package responsibilities. Keep Compose responsible for presentation and
  UI-local state, lifecycle-scoped state holders for orchestration, domain
  code for deterministic policy, and repositories for persisted state. Use
  typed navigation with stable IDs. Reuse existing ownership and contracts
  before adding layers, modules, or libraries.
- Keep blocking work off the main thread. Scope asynchronous work to its true
  owner, propagate cancellation, and make retries, concurrent writers, and
  partial failures safe. Preserve durable state independently of UI state.
  Keep Room migrations, exported schemas, versioned snapshots, drafts, and
  preferences compatible with existing user data. Test recovery and upgrade
  paths when their contracts change.
- Localize every user-facing surface, including actions, errors, notifications,
  semantics, and artwork descriptions. English defines the resource contract.
  Preserve aggregate string, plural, and array parity and format signatures
  in every locale declared by the app. Use natural local brewing terms,
  platform plural rules, number and date formats, and explicit units.
  Preserve recipe facts and quantity meaning under translation. Check
  expanded text and spoken quantities in affected contexts. Exact guidance
  follows its separate reviewed locale admission workflow. App language
  support alone cannot qualify an exact recipe translation.
- Keep version pins in `gradle/libs.versions.toml` and package authentication
  in `settings.gradle.kts`. Preserve scoped registry authentication and the
  supported credential lookup and diagnostics. Use documented approved
  known-signer builds when testing signature-protected Mindlayer behavior.
  Preserve standard debug fallback, production app identity, and separate
  authorized release signing. Keep credentials, keystores, and auth command
  output out of source, logs, artifacts, and screenshots.
- Use Tracebox as the production diagnostics backend. Use static templates,
  privacy-classified arguments, and allowlisted codes, counts, and timings.
  Never record raw OCR, images or private paths, prompts, model responses,
  private coffee data, credential values, or exception messages in diagnostics.
  Preserve runtime process isolation, no-backup storage, disabled-capture
  and deletion behavior, and review of the exact export before Android
  save/share. Keep automatic transport out of the app.

See the [translation guide](.github/instructions/translations.instructions.md),
[exact localization workflow](docs/brewing/p1-exact-guidance-localization-workflow.md),
[package authentication and debug signing](README.md#requirements), and
[Tracebox integration contract](docs/tracebox-integration.md).

## Verify the affected journey and the claim

Choose the least expensive evidence that establishes the observable result.
Use focused behavior tests for credible regressions, relevant existing gates,
and rendered interaction review for changed UX. Substantial workflow decisions
should use realistic content and observed use where feasible. Record the basis
of a decision and distinguish engineering review from usability evidence.

- **Brewing:** Check source fidelity, calculation and unit boundaries,
  stage/clock contracts, alerts where affected, and one complete representative
  journey from preparation to history. Exercise affected interruption,
  background, resume, cancel, and recovery paths. Inspect realistic rendered
  states for visual and physical accuracy, timing legibility, motion and
  reduced motion, safety, accessibility, and long localized content. A
  physical brewing, yield, or taste claim needs corresponding physical evidence.
- **Capture and inventory:** Exercise capture or import through review,
  correction, and save, including manual entry and affected recovery paths.
  Check stale work, rejected fields, retry/discard, and the applicable
  consumption, correction, history, and undo behavior. Use independently
  annotated, representative labels and absent-field controls for recognition
  claims. Include relevant layouts, scripts, lighting, and real packaging.
- **Recognition and performance:** Compare the same cases at the same boundary
  against deterministic and simpler baselines. Report useful correct fields,
  omissions, wrong suggestions, correct abstentions, correction effort, and
  time to editable review and usable results. Measure cold/warm latency and
  resource impact where relevant. Identify artifact, provider, model, input,
  and device conditions. Offline text replay, an emulator photo-to-save run,
  and live on-device inference answer different questions.
- **Evidence:** State what was compiled, exercised, visually inspected, or
  reviewed and what remains unverified. Passing structural validation or a
  build establishes that check's contract. It cannot establish recipe
  truth, actual brewing, natural translations, accessible use, or broad
  recognition reliability. Keep required gates in force when a check is
  unavailable.

### Validation budget on this workstation

Coordinate access to the shared AVD with other active chats before restarts,
installs, or UI actions, and respect reserved native-test windows. When runtime
testing is warranted, use only an existing configured AVD or available device
at the highest stable Android API level among eligible targets. For AI
integration, eligibility requires the 8 GB RAM floor. Exclude the 4 GB
Android 17 AVD from AI validation, including short smoke runs. The RAM floor
does not set an allocation for ordinary Android work. Do not create, clone,
or substitute an older eligible AVD or run a cross-API matrix. Use permitted
build and static checks if the target is unavailable and report the runtime gap.

On this Windows PC, do not undertake expensive or long-running local Mindlayer
inference, model conversion, or corpus work without explicit authorization for
this PC. Reuse relevant evidence and choose
resource-light checks. See the [October extraction failure review](docs/reviews/2026-10-28-coffee-bag-extraction-failures.md)
for the failed run and its limits. Do not repeat it to validate documentation.

### Release discipline

Before building or publishing a release, add a complete user-facing entry
to [CHANGELOG.md](CHANGELOG.md) with the release version and date in the
existing Keep a Changelog structure. Cover user-visible additions, changes,
fixes, removals, and applicable upgrade notes. Empty, placeholder, and
retrospective entries do not qualify. Match the changelog version to
`versionName` and the release tag where applicable. Require the relevant
release validation suite, including localization and asset gates, release
lint and optimization checks, and optimized-artifact smoke validation as
applicable, before declaring readiness. Follow the documented unsigned
artifact and separately authorized signing and publication paths.

See the [release workflow](.github/workflows/release-apk.yml) and
[release optimization and smoke checks](docs/release-optimization.md).

## Repository evidence and current limits

This baseline was inspected on 30 November 2026. Use it to locate the existing
implementation and distinguish it from the standards above. Recheck the
owning sources for the revision and artifact under review.

| Area | Existing implementation and evidence boundary |
| --- | --- |
| Brew and design | The [Compose theme](app/src/main/java/com/adsamcik/starlitcoffee/ui/theme/Theme.kt) uses Material 3 Expressive and its expressive motion scheme. Brew includes calculator preparation, guided and timer paths, and tea steeping through the same entry point. Typed stage plans and persisted sessions support recovery. The [minimal-flow verification](docs/brewing/minimal-flow-20261029/verification.md) records scoped native cases and fixed-clock captures, with physical brewing, full TalkBack traversal, and motion quality outside its evidence. |
| Recipes and languages | The [method research validation](docs/brewing/research/2026-10-02-method-guides/VALIDATION.md) records 17 editorially reviewed methods. Research scope and prototype coverage do not define executable coverage. The app interface and Pulsar learning guide cover [23 supported languages](app/src/main/res/xml/locales_config.xml). At this baseline, the [exact P1 release gate](app/src/main/java/com/adsamcik/starlitcoffee/ui/guidance/P1ExactRecipeReleaseGate.kt) names English only for production locale coverage, with separate hardware, source, stage, and art gates even in English. |
| Recognition and inventory | The current photo flow uses bundled OCR, optional Mindlayer enrichment, and durable editable review before save. Inventory distinguishes identity, physical packs, and usage records, with grinder memory and brew logs. The [October extraction review](docs/reviews/2026-10-28-coffee-bag-extraction-failures.md) records readiness and failed extraction in the tested setup. It cannot establish current quality across labels, providers, or physical devices. |
| Build and verification | The app builds from `app` with pinned dependencies and separately owned Mindlayer and Tracebox packages. JVM checks, native tests, localization and asset validation, and optimized release checks cover different contracts. The version catalog, app build, packaged resources, runtime entry points, accepted ADRs, and active workflows determine current behavior and gates. Older context notes and dated designs can describe superseded behavior. |
