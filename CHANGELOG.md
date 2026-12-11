# Changelog

All notable changes to **Starlit Coffee** are documented here.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

## [1.7.0] — 2026-12-11

### Added

- **Coffee collection** — find your saved coffees, bags, and tastings in one
  place. Add another bag directly to a saved coffee, and log a tasting with an
  optional rating and notes without starting a brew or using beans.
- **Share and import a coffee** — share a readable summary or a Starlit Coffee
  file. Import the file into an editable review and save it as a tasting.
- **Guided tea steeping** — choose Tea in the Brew method picker, adjust the
  steep time, and follow the water temperature and finishing cue. Tap **Done**
  after steeping to save the tea type, target temperature, and steep timer
  duration in **Log → All**.

### Changed

- **Add coffee** — type directly into coffee fields, choose a pack weight in one
  tap, and open the calendar from a date field. Label readings stay available
  alongside the fields they describe.
- Coffee suggestions search the full saved history. Weight shortcuts reuse
  previous pack sizes, and the decaffeination method accepts saved, standard,
  or custom entries.
- Optional Mindlayer label recognition requires a device with at least 8 GB
  of system RAM. Built-in text recognition and manual entry remain available
  on devices below that threshold.

- **Unified coffee scan** — one camera reads labels, barcodes and QR codes, with
  photo import available from the same scan screen and manual entry close at hand.
- **Coffee-label review** — edit the coffee name and roaster directly, expand
  individual details beside their source photo, and choose uncertain readings
  explicitly. Connected warm field groups, readable source excerpts and localized
  date/decaf choices keep corrections in context. Missing optional details stay
  quiet. Add options are fully tappable, and typing continues while history
  suggestions are open. Returning to a draft keeps its
  place, and save failures offer a retry without losing edits.

- **Simpler live brewing** — an open clock and bloom layout puts the current
  quantity and action first. Recipe reading, step help and timer controls stay
  close at hand, while another running brew remains accessible below the main
  action. Source warnings and physical confirmations remain visible; reading
  or pausing guidance does not pause extraction.
- **Accessible brewing layouts** — clock labels retain explicit hour/minute
  units, unknown start times remain unknown, and narrow screens and larger text
  keep the primary action and named background-brew controls reachable.
- **Learn recipes** — each brewer uses the same layout with shorter recipe names
  and the available quantities beneath them.
- **Brew calculator** — cup shortcuts display their volumes and stay scrollable
  when the labels need more room.
- Updated translations for brewing controls and reviewed brewing guides.
- Updated the local diagnostics library to Tracebox `0.1.0-alpha.9`.

### Fixed

- Label scans use more of the printed layout to distinguish coffee names,
  roasters, and producers, and can read marked roast scales and Czech label
  notes. Matching coffees from your collection can help interpret visible
  evidence during review.
- Coffee-label scans can suggest a prominently printed coffee name for review
  even when the label omits a separate name caption.
- Coffee scanning in the optimized release opens the camera and reads text from
  imported bag photos.
- Coffee-label drafts and saved bags preserve unknown caffeine status when the
  label does not establish it. Existing coffee records and brew history are kept.
- Adding a new coffee pack from Brew now lets you leave the coffee type unset
  or explicitly choose **Not decaf** or **Decaf**.
- Coffee-name suggestions preserve corroborated printed spelling and include
  title numbers supported by the label.
- Coffee-label scans can use clear printed details even when enhanced recognition
  is unavailable. Scans return to review after a stalled enrichment attempt and
  keep a printed producer separate from the coffee name.
- Coffee-label scans no longer infer bean origin from countries where a product
  is sold. Confident vocabulary refinements affect the selected field, model
  evidence remains available for review, and refined OCR regions keep the
  correct photo coordinates.
- Interrupted scans retain usable partial results. Removing photos clears
  unsupported automatic readings while preserving edits, empty captures stop
  processing, and restored rescans wait for the saved coffee list to load.

### Upgrade notes

- Existing coffee records, bags, and brew history are kept. Open
  **More → Coffees** to find the collection and tasting history after updating.

### Security

- Updated Android build-tool and lint dependencies to address known
  advisories, including Bouncy Castle `1.87`, jose4j `0.9.7`, JDOM `2.0.6.1`,
  Commons Lang `3.22.0`, and HttpClient `4.5.14`. These updates apply to the
  build environment.
- Dependency-file changes on `main` now refresh GitHub's resolved dependency
  inventory automatically, including the isolated Android lint toolchain.

## [1.6.0] — 2026-10-15

### Added

- **Visual brew notifications** — a centered coffee cup fills with timer progress,
  with compact hour/minute labels and seconds shown during the final three minutes.
  More space is available for brew and stage titles.
- **Cup preset visibility** — hide the cup row from Settings → Cup presets for
  a simpler calculator. The choice is remembered, with brewer, ratio and delete
  controls still available above the keypad.
- **Clearer cup shortcuts** — evenly spaced cups show their saved volumes;
  narrow windows and larger text scroll without hiding custom presets.
  Brewer controls stack on narrow screens with larger text to remain readable.
- **Reviewed brewing guides** — More → Learn includes 17 source-backed procedures
  with equipment details, quantities, clock origins, completion cues and optional
  explanations. Read at your own pace or prepare a durable brew from the same
  recipe. The 30 g / 480 g Chemex guide remains separate from the 42 g / 700 g recipe.
- **App-wide brew timers** — running brews remain accessible across navigation
  and continue outside the app. When multiple brews are active, choose which to
  reopen. Custom reminders, quiet ongoing notifications and due alerts use the
  persisted session. Cold-brew Start offers a guide or a timer, with a
  refrigerated default and editable duration or start time.
- **Coffee and grind memory** — preparation remembers compatible settings for a
  coffee type, coffee or physical pack, with a temporary setting for one brew.
  Existing stock and brew-history links survive the database upgrade.
- **Illustrated equipment choices** — a consistent, theme-tinted family of
  brewing-method, filter and grinder visuals across setup, set selection,
  preparation and brew history. Onboarding can create multiple brewing sets,
  customize their starting recipes and choose which opens first.
- **Brewing sets** — switch between named Home, Work, espresso and filter
  equipment combinations. Each set remembers its own ratio, amount, quantity,
  filter and grinder. Settings manages the same set list; existing method
  preferences and named calculator favorites migrate automatically.
- **Chemex brewing** — select Chemex in the everyday Brew flow, with remembered
  setups, medium-coarse grind guidance, bonded-filter preparation, and a guided
  bloom, pour, drawdown, and serving session. Starting recommendations use a
  1:16 ratio, 93–96 °C water, and a 4–5½ minute brew window; drainage is confirmed
  before serving. The existing six-cup exact recipe is now named Chemex.
- **Remembered brewing setups** — each method remembers its ratio, calculator
  amount and selected quantity, filter, and grinder. Named favorites such as
  Home and Work can be selected directly on the Brew screen and preserve the
  complete calculator expression.
- **Scan to brew** — the Brew screen can scan a saved coffee barcode and match it
  to bags still in stock, then continue brewing with the selected amount. Shared
  barcodes offer a bag choice; scans without an amount select the coffee first.
- **Private, user-controlled diagnostics** — Tracebox now records bounded,
  privacy-aware app logs and JVM, ANR, OS-exit, handled-exception, and native
  failure context locally. A simple Settings screen lets users review the exact
  package before sharing or saving it, adjust advanced capture policy, or
  delete all Tracebox data; nothing is uploaded automatically.
- **Illustrated NextLevel Pulsar guide** — Learn now includes Jonathan Gagné's
  20 g / 340 g steeped-bloom method as an eight-step, evidence-backed guide with
  reviewed Pulsar-specific artwork, explicit valve states, drawdown guidance,
  grind troubleshooting, and safe handling by the brewer base.
- **Resumable coffee-label drafts** — camera and gallery scans now open an
  editable draft immediately, preserve partial fields and staged photos across
  navigation or process recreation, and remain available from the bean list
  until explicitly saved or discarded.
- **Bundled label reading** — on-device ML Kit text recognition now provides the
  dependable baseline for every supported device. Optional Mindlayer
  enrichment can add more detail without blocking capture, review, editing, or
  manual entry.
- **Plan by coffee in the cup** — the preparation calculator can optionally
  treat a water-side amount as desired beverage output, then estimate the dry
  dose and water to pour with method-aware input-to-cup loss. The estimate is
  available only where a defensible generic model exists and is clearly marked
  as approximate.
- **Optional brew calibration** — completed brew logs can record precise water-in
  and in-cup measurements. Future estimates learn conservatively from matching
  brewing processes and beans while retaining safe built-in defaults for new or
  lightly sampled setups.
- **Coffee-use tracking without guided brewing** — active bags now offer a quick
  gram-based usage entry that updates remaining weight, contributes to dose
  estimates, appears in the bag's history, and can be undone immediately.

### Changed

- **Consistent cup and vessel icons** — all 28 choices are refined through image
  generation, preserving their original vessel profiles with balanced rims,
  rounded handles and restrained seams. The generated contours are traced for
  crisp, theme-tinted rendering throughout the app.
- **Simpler cup preset settings** — clear cup rows and a labeled Add preset action,
  with calculator visibility in the same card and reset in its menu. Decorative
  color dots and the unused color picker are removed; saved cup amounts stay intact.
- Optional AI label recognition now uses Mindlayer `1.0.0-alpha.9` and resumes
  after idle disconnect or automatic reconnection without repeating setup.
- Updated the Android libraries and build tools, including Kotlin `2.4.21`,
  Compose BOM `2026.09.00`, Material 3 `1.5.0-beta01`, Android Gradle Plugin
  `9.4.1` and Gradle `9.8.0`, alongside camera, navigation, storage and
  background-work library updates.
- **More expressive bloom animations** — all 44 animations now grow and unfold
  more clearly, with intact petals, steadier positioning, and polished finishes
  in light and dark themes. Finished previews match the bloom shown while brewing.
  Latte bloom now unfolds into a warm milk-foam heart with a progressive
  pull-through finish.
  Coffee plant now grows fuller glossy foliage and four cherries that ripen
  through the final frames.
  Cherry tomato now grows clustered fruit and yellow blossoms toward its richer
  original finish.
  Raspberry now develops fuller branching, textured berry clusters and white
  blossoms toward its richer original finish.
  Strawberry, Blueberry and Blackberry now grow toward fuller, distinct berry
  plants with retained blossoms and progressive fruit ripening.
  Twelve flower and coffee animations now retain richer final compositions,
  with staged growth and purposeful development through their final frames.
  Bloom growth now spends longer developing stems and buds, with the completed
  pose reserved for the end of the countdown.
- Grinder choices now require a source-backed recommendation for the selected
  method and filter. Five precisely identified models use their actual setting
  notation, including Ode's numbered subdivisions and Niche's stepless dial.
  Encore ESP starts now follow its own manual. DF64 and uncited method/filter
  predictions were removed; unsupported combinations use texture guidance.
- The calculator shows only quantities supported by the selected brewing method,
  with the remaining cards expanding to fill the available space.
- Calculator ratios now start from the selected method's default and offer
  method-specific choices, including half-step espresso ratios. On first use
  after upgrading, the previous global ratio is replaced by each method's
  default because its original brewing method was not recorded.

- The calculator now presents coffee, water in, and in-cup output as three clear,
  directly tappable quantity cards, with expressive selection styling and no
  extra editing label or explanatory clutter.
- Notifications now use a quiet monochrome cup-and-steam mark derived from the
  app icon, keeping status-bar and notification surfaces clean and legible.
- All 23 supported languages remain available for the app interface and the
  new Pulsar guide. Exact-recipe technical guidance now releases only for
  independently reviewed locales; canonical English is currently eligible,
  while the other packaged exact locale packs remain fail-closed.
- Pulsar learning steps now explain the 20 g / 340 g recipe as a 1:17
  coffee-to-water ratio, identify the 60 g bloom as a cumulative 1:3 target,
  and distinguish the final 340 g scale reading from the 280 g added after the
  bloom. Grind and timing guidance now stands on Pulsar-specific feedback
  instead of assuming familiarity with another brewer.
- Learning guides now use a more expressive, image-led step layout with clearer
  progress in a slimmer anchored header, smoothly animated progress, and
  directional transitions that move only the changing step content. Richer
  completion cues and a compact action dock remain comfortable on phones and
  tablets. The
  guide selector now groups brewers by method, gives each brewer a distinct
  generated tactile icon matched to its physical shape, and separates recipe
  names from quantity details. It opens directly on those methods without a
  redundant introductory banner.
- Coffee-label recognition now updates the open form progressively. Save stays
  available while more details are checked, user-edited or focused fields are
  never overwritten by late results, and provider/setup language appears only
  as a contextual recovery action.
- Label Recognition has one ordinary setting with a safe default; service and
  model diagnostics remain debug-only. Camera denial offers photo selection and
  manual entry instead of a dead end.
- Background completion notifications now describe a coffee draft outcome and
  return to the exact draft that produced them.
- Bag scans now use one five-minute deadline across WorkManager restarts, and
  Mindlayer connection checks stop after five seconds instead of waiting
  indefinitely. When time runs out, the editable fields already found are
  returned rather than leaving analysis running forever.
- Optional AI label recognition checks the required OCR/chat model readiness
  before starting analysis, so unavailable models lead to setup and recovery.
- Saved barcode and QR data now takes precedence over AI guesses, and AI-only
  values no longer appear as high-confidence facts.

### Fixed

- Starting Bloom now resumes a paused timer before beginning the bloom countdown.
- Quick brew ratings preserve existing notes and flavor tags.
- Weak and strong taste feedback remain distinct from sour and bitter feedback,
  so future coaching reflects the observation that was actually selected.
- Choosing a new bag from a rescan preserves an editable, resumable new-bag
  draft instead of returning past the inventory or retaining the former target.
- Correcting a coffee's name, roaster or decaf status updates its reusable
  identity, so later packs use the corrected details without changing history.
- Mindlayer connection and prompt tests now guide users through installation and
  approval, enable enhanced label recognition, and continue the selected test.
  The regular Settings control identifies Mindlayer, supports enabling and
  disabling it, opens Mindlayer for model setup and integration options, and
  links to Google Play for installation and updates.
- AI label checks now start with a bounded context instead of oversized model
  warmup. Requests that exceed the available context receive one smaller retry
  that preserves the original label text and the scan deadline.
- Label-recognition setup now shows opening and failure feedback, falls back to
  the installed Mindlayer app when needed, and retries only after a destination
  actually opens. Screen readers announce meaningful recognition and recovery
  changes without repeating changing field counts.
- Scan support diagnostics now include recognition progress and recovery events,
  distinguish malformed AI responses from usable results, and retain safe failure
  codes and scan correlation in reviewed exports. Capture and deletion remain
  controlled by Diagnostics.

- Rescans now show ongoing label recognition and contextual recovery actions.
  Available changes remain reviewable while recognition runs, and saving partial
  results is labeled clearly instead of presenting an unfinished scan as complete.
- Coffee-label recognition now offers retry for connection and model failures
  instead of asking already-authorized users to approve it again. Missing models
  retain the setup action, and genuine authorization failures retain approval.
- AI troubleshooting records now honor diagnostic capture and deletion controls,
  retain only typed outcomes and numeric measurements, and remove old raw AI
  output and error samples on upgrade.
- Coffee-label scans now fall back to bundled text recognition when Mindlayer
  recognition or its connection wait times out, while preserving cancellation
  and the original scan deadline.
- Espresso now supports planning by the amount in the cup at its dose-to-yield
  ratio; its yield is no longer displayed as water input in the calculator.
- GitHub Packages setup now verifies access to both dependency versions, reports
  credential failures without exposing tokens, and lets build/CI credentials
  override stale local tokens. Gradle also finds standard Windows GitHub CLI
  installs and sends authentication on the first registry request.
- Updated diagnostics and logging calls for the upgraded Tracebox API, preserving
  private-value redaction and restoring compilation with the new dependencies.
- Background brew alerts now begin at the moment the live brew screen is
  backgrounded, without replaying bloom or pour transitions that were already
  due while the app was in the foreground.
- Exact Learn guides now merge authored teaching copy with the executable
  recipe contract, showing dose, every input, ratio semantics, temperature,
  grind scope, equipment, timing, cumulative and incremental water, completion
  semantics, and source provenance instead of hiding the technical targets.
- Source-defined time boundaries now prevent early stage advancement while
  retaining observations and measurements made before the boundary. Safety
  severity is authored independently from illustration-review priority, with
  semantic, action-local warnings for true hazards.
- Exact-recipe release eligibility now consumes open evidence and hardware
  blockers and requires an independent full-resolution, phone-scale, mechanics,
  and alt-text verdict bound to the packaged drawable SHA-256. Tracker approval
  metadata alone no longer releases artwork.
- The independent pixel audit now covers all 114 exact-stage illustrations.
  It approves 103 and holds 11 incorrect frames: nine generic batch-brewer
  views, the Switch frame that drains while its valve should be closed, and the
  screw-phin frame whose hand pose implies unsafe downward pressure.
- Moccamaster batch recipes now require the KBGV Select, #4 cone paper, glass
  carafe, automatic drip stop, and correct half/full selector instead of
  accepting generic flat-basket hardware.
- Legacy AeroPress guidance now uses only the standard upright orientation on a
  sturdy vessel with hands clear of the outlet. Cold brew now steeps covered at
  4 °C or colder and is served or refrigerated promptly after filtering.
- Cezve recipes are accurately labelled as app-authored adaptations and remain
  blocked pending pot-headroom and heat-state review. The unsupported
  screw-insert phin remains blocked, while the gravity-phin range is restored to
  91–96 °C.
- Exact Full guidance omits repetitive generated explanations, legacy V60 copy
  follows the selected recipe's pour cadence, and unreviewed localized legacy
  AeroPress/cold-brew overrides fall back to the corrected English safety copy.
- The Clever water-first guide now follows its named source: break the crust at
  2:00, let it settle for 30 seconds, release at 2:30, and expect roughly one
  minute of drawdown instead of releasing half a minute early.
- Pulsar guide illustrations now use genuine transparency across every
  disconnected outer background region instead of exposing a rasterized
  checker pattern on the guide card.
- Learning guides now resolve the same supported language as Android's packaged
  resources, so devices using an unsupported system language correctly receive
  the released English curriculum.
- Saving or discarding a scan now writes a durable terminal marker so late
  workers, retries, recovery, and notifications cannot resurrect or overwrite
  the closed draft. Active draft photos are excluded from startup cache expiry.
- Model setup failures now lead directly to Mindlayer's Models screen, while
  transient busy/resource errors honor the SDK retry hint within a small cap.
- Cancelling an outer scan deadline continues through provider-level timeout
  handling so native Mindlayer inference receives the cancellation promptly.
- Unknown or malformed decaf output stays unset instead of being guessed, and
  Skip AI now opens the latest saved OCR/barcode result without rerunning OCR.

## [1.5.0] — 2026-08-11

### Added

- **Durable staged brewing** — active brews now use an ordered, method-aware
  stage plan that can be restored after the app or process leaves the foreground.
- **Learn and live guidance foundation** — the same brewer-profile content can
  support a standalone learning flow and concise, stage-specific guidance while
  brewing.
- **Background continuation for bounded stages** — timed stage transitions can
  surface a direct-return alert when the relevant brew is not open on screen.
- **Opt-in guidance translation previews** — all supported app languages can
  preview the complete exact-recipe curriculum. Preview copy is clearly marked,
  stays disabled until the user consents, can be turned off from brew setup, and
  retains the canonical English warning beside safety-critical translations.

### Changed

- **Smaller, verifiable release builds** — production packages now use AGP 9.3's
  integrated R8 code and resource optimizer, with automated checks that confirm
  obfuscation and preserve the retrace mapping for diagnostics.
- **Noncommercial project license** — Starlit Coffee is now source-available
  under PolyForm Noncommercial 1.0.0. Commercial use requires a separate
  license from the project owner.
- **Existing brewer curricula** now resolve through the shared profile and
  guidance catalogue rather than falling back to a generic brewer experience.
- **Active-brew Picture-in-Picture** is limited to bounded timed stages and
  presents a compact current-action timer.

### Fixed

- Automatic stage deadlines are reconciled through the persisted session state
  when the brew screen becomes active again, so a completed foreground countdown
  does not wait for a separate recovery path.
- **Readable full-screen dim mode** — brew timers now resolve status colors from
  the active dim theme and paint the dark canvas behind display cutouts and hidden
  system bars, keeping timer guidance legible without shifting controls.

### Release status

- **P1 exact guidance is available in reviewed English.** The other 22 app
  locales package complete, structurally validated preview translations behind
  explicit consent. They are never labelled as reviewed, unresolved glossary
  terms remain hidden, and safety-critical steps retain their English warning.
  Promotion from preview to reviewed guidance still requires the locale-specific
  editorial, evidence, accessibility, theme, and device gates.

## [1.4.0] — 2026-07-25

### Added

- **Brewing companion** — a live brew can now enter a compact,
  phase-and-timer-only Picture-in-Picture window when the app is minimized.
- **Background brew alerts** — an ongoing notification keeps the elapsed timer
  recoverable outside the app, while bloom completion and recipe target time
  arrive as high-visibility alerts that return directly to the brew.
- **Brew vibration themes** — Soft, Classic, and Bold haptic personalities now
  give minute markers, bloom warning/completion, and target-time cues distinct
  meanings. The selected theme is available in Settings and applies to
  background alert channels as well as on-screen haptics.

- **Adaptive large-screen layouts (Android 17 / SDK 37)** — on `sw>=600dp` the
  portrait orientation lock is ignored, so the app now adapts to tablets,
  foldables, landscape, and desktop windows: a side **navigation rail** replaces
  the bottom bar on wide windows; the **calculator** splits into a display +
  settings pane beside the keypad in wide landscape; and the **brew log** becomes
  a list-detail view with the selected entry shown alongside the list on large
  screens. Width is tracked live via a new `WindowWidthClass` so resizing and
  rotation reflow instantly.

### Removed

- **Non-bloom timer animations** — dropped the scene/object spritesheet themes
  that don't depict a flower opening (fantasy citadel, cyber city vines, pixel
  micro-world, tabletop adventure map, alchemy astrolabe, espresso robot, space
  habitat ring, nerd library nook, arcade platformer level, clockwork dragonfly,
  observatory dome, cyber-alchemy engine, tabletop space colony, observatory
  library) plus the cursed-relic medallion and the orphaned punk-theme assets.
  The bloom picker now keeps only true floral, fruiting-plant, and coffee blooms.

## [1.2.0] — 2026-06-07

The **AI coffee-bag scanning** release. The bag-scan path was rebuilt end to
end around the on-device Mindlayer LLM: a guided capture flow, a durable
multi-stage extraction pipeline (OCR → text LLM → cropped vision → combine),
live progress, and a corpus-backed quality harness. Ships alongside a brew-timer
refresh, dim-mode rework, expanded localization, and a broad build/lint/warning
sweep.

### Added — AI bag scanning

- **Guided bag-scan capture** — a single full-screen flow that captures front /
  back photos, lets you "scan more", and starts extraction after the first
  photo, refining as more arrive.
- **Durable on-device extraction** — bag-label analysis runs through a
  WorkManager job so it survives app backgrounding and process death, with an
  ongoing foreground-service progress notification and a "tap to review" result
  notification.
- **Phase-aware progress UI** — the analyzing screen and notification now show a
  determinate, per-stage bar (reading the label → understanding the details →
  inspecting the image → combining → finishing) instead of an opaque spinner.
- **Final combine / name-selection pass** — a text-only reconciliation pass
  consumes only the structured outputs of the prior text and vision passes (plus
  the user's known-value vocabulary) to choose the single best value per field,
  especially proper-noun identity fields like name / roaster.
- **Cropped-label vision pass** — a single multimodal pass over the detected,
  cropped label region recovers identity and concept fields (name, roaster,
  origin, region, variety, process, roast level, tasting notes, decaf) and
  visual-only cues such as a roast-level dot scale or decaf icon.
- **Hierarchical OCR** with region-targeted re-recognition for mashed text,
  **front + back photo fusion**, **"roasted for" (Filter / Espresso / Omni)**
  roast-purpose extraction, multi-page cross-reference, and brand-logo vs
  product-sticker name/roaster disambiguation.
- **Language-blind extraction prompts** — concept fields are translated to
  canonical English while proper nouns stay verbatim, with no per-language
  vocabulary tables.
- **Mindlayer consent flow** surfaced from the add-bag "AI unavailable" card; an
  **Analyzing screen** with Skip-AI and run-in-background; **gallery import**;
  **tap-to-view full-screen** bag photos; and **AI-label-focused thumbnails**.
- **Quality harness** — a committed synthetic coffee-bag corpus, a JVM scoring
  harness, an instrumented LLM benchmark, and a Q0 best-case extraction gate.

### Added — Brewing & UI

- **Cup preset editor** screen and navigation.
- **Bloom spritesheet selector** with new artwork, runtime grid parser
  hardening, and an ambient-occlusion-style halo.
- **Dim mode** reworked into a theme override with a force-dark-in-light
  sub-toggle and a frozen fullscreen layout.
- **Brew-timer hero** swapped to the target total water; redundant Bloom pill
  removed; water-target hero kept readable with the time window moved to the Now
  pill.
- **"Show brewing instructions"** Settings toggle.
- **Rating-reminder notification** and a bag-selection prompt.

### Changed

- **Mindlayer SDK → 1.0.0 (v1 API)** — gallery-photo OCR migrated from ML Kit to
  Mindlayer, the SDK is warmed off the main thread at startup, and AI service
  binding is declared via a `<queries>` package-visibility block (Android 11+).
- **Bag fields are now LLM-only** — the legacy regex field extractor was removed;
  the LLM is the single field source over merged OCR text (text-only enrichment).
- **AI inference timeouts raised to ≥ 5 minutes** to match the Mindlayer 5-minute
  single-inference server cap, so a legitimately long on-device generation is no
  longer aborted client-side.
- **`versionCode`** bumped `2 → 3`; **`versionName`** bumped `1.1.0 → 1.2.0`.

### Fixed

- **Status sentinels** (`not_visible`, `uncertain`, …) no longer leak into the
  "Detected Details" chips when the model places a status token in the value slot.
- **Camera freeze** during AI scanning resolved by keeping inference and bitmap
  marshalling off the main thread.
- The scan no longer **tells users to retake the photo** when the failure was
  that the AI service was simply unavailable.
- **Native LiteRT-LM crash** avoided by prewarming the CPU backend before the
  first inference.
- DataStore recovery, atomic LiveScan state and accumulator-job resilience,
  Mindlayer availability reporting, dark-mode primary-button readability, and EXIF
  rotation on photo previews.

### Engineering

- Broke the `scan ↔ data.network.llm` package cycle; extracted
  `BagFieldContextMapper`, `BrewDerivation`, and `BrewTimerController`; made
  `logBrew` atomic via a `TransactionRunner`.
- Added a `MigrationTestHelper` safety net and fixed schema drift; instrumented
  benchmark + corpus tooling.
- Cleared Android Lint errors/warnings, swept Kotlin compiler warnings, pruned
  dead code and unused resources, and adopted AndroidX KTX extensions.

### Localization

- **9 locale translations** added with per-app language configuration.

---

## [1.1.0] — 2026-05-27

First post-launch release. Focused on the Android 16 / SDK 37 platform jump,
cleanup of experimental work, and a clean build pipeline.

### Added

- **Android 16 (SDK 37) support** — `compileSdk` and `targetSdk` raised to 37,
  predictive back gesture opted in, and tablet/foldable configuration changes
  declared so the activity handles screen-size, smallest-width, density, and
  layout-direction transitions without restarting.

### Changed

- **AGP 9.2.1 + new DSL migration** — moved the build script to AGP's new DSL
  surface (`ApplicationExtension`, `androidComponents.sdkComponents.adb`),
  silencing all `android { … }` DSL deprecation warnings ahead of AGP 10.
- **`versionCode`** bumped `1 → 2`; **`versionName`** bumped `1.0.0 → 1.1.0`.
- **Kotlin compiler warning sweep** — repository now builds with zero `w:`
  lines across `compileDebugKotlin`, `compileReleaseKotlin`,
  `compileDebugUnitTestKotlin`, and `kspReleaseKotlin`. Notable migrations:
  - Opted in to the future `param + property` annotation default
    (KT-73255) via `-Xannotation-default-target=param-property`.
  - `rememberModalBottomSheetState(skipPartiallyExpanded = true)` →
    `rememberBottomSheetState(initialValue = Hidden, enabledValues = …)` in
    five sheets / screens.
  - `Locale("xx")` / `Locale("", code)` → `Locale.forLanguageTag(…)` /
    `Locale.Builder().setRegion(…)` in coffee dictionary & metadata
    normalizer plus their tests.
  - `Context.VIBRATOR_SERVICE` → `getSystemService(Vibrator::class.java)`.
  - `Window.statusBarColor` removed; relies on `enableEdgeToEdge()` for
    transparent system bars.
  - `CancellableContinuation.resume(value, onCancellation)` → single-arg
    `kotlin.coroutines.resume`.

### Removed

- **Experimental brew audio pipeline** — the spectral / probe / flight-recorder
  audio detection stack is gone. Brew progression is now driven entirely by
  the timer + user input, simplifying the codebase and removing the
  microphone runtime permission from the on-device experience.

### Clarified

- The **"No grinder"** option in setup now explicitly covers grinders that
  are not in the picker list, so users with off-list gear don't feel
  forced to skip the question.

---

## [1.0.0] — 2026-05-26

Initial public release. Everything below is the cumulative work that
shipped in version `1.0.0` (`versionCode = 1`).

### Highlights

- A Pulsar-first multi-method brew companion: dose / water calculator,
  guided timer with bloom and pours, brew log with ratings, on-device
  coffee-bag inventory with OCR + barcode scanning, and an experimental
  on-device LLM extraction path.

### Added — Brewing

- **Multi-method brew flow** with method-specific math, stages, and
  guidance for Pulsar (paper, 19K, 40K filters), V60, Aeropress, French
  press, espresso, moka, and cold brew (passive duration).
- **Calculator screen** — dose / water / ratio numpad with locked ratio
  presets, strength offsets (`LIGHT`, `BALANCED`, `STRONG`), and ratio
  guardrail warnings that propagate into the brew flow.
- **Guided brew timer** with bloom + pour phases, valve-state cues,
  next-action surface, target time / temp / valve hints, drift feedback,
  pause / resume, and a Finish action.
- **Bloom timer animation** — 17 punk-themed spritesheets with fair
  rotation across blooms; spritesheet locked per brew.
- **Smart context cards** below "Start Brewing": post-brew check-in,
  Bag Age Wisdom, Use Me First (freshness triage), One Twist
  (single-variable experiment suggestions).
- **House Favorites** — save and load recipes from the home screen.
- **Share a Cup** — share brew details from the log detail screen.
- **Screensaver / dim mode** — `DimImportant` overlay system that dims
  the timer UI when running idle; user-toggleable preference, default on.
- **Onboarding flow** with method, filter, grinder, and cup setup.
- **Cup presets** — full-color vessel icons, reachable color and icon
  picker, default colors restored on reset.
- **Per-bag grind settings** with grind preview, bag auto-rotation,
  and decaf-aware coarsening rules.
- **Grinder dial recommendations** for Pulsar across Comandante C40,
  Encore ESP, DF64, Ode Gen 2, Niche Zero, and ZP6 Special, grounded in
  community and vendor sources.

### Added — Coffee tracking

- **Coffee bag inventory** with manual entry, weight tracking, freshness
  / expiry surfacing, and per-bag brew history.
- **Bag scanning pipeline**: guided camera flow, ML Kit barcode
  scanning, Open Food Facts barcode lookup, OpenCV preprocessing, dual
  text-detection-based alignment, regex-driven OCR field extraction
  with Unicode-aware boundaries and Danish + Czech language hints.
- **Live continuous scanning** with frame evidence accumulator, OCR
  consensus engine, additive confidence, rescan-with-delta-detection,
  visible LLM status indicator, golden-frame JPEG capture, and
  Snap & Approve confirmation UI.
- **On-device LLM extraction** via Mindlayer SDK (LiteRT-LM backend) —
  14-field OCR-guarded extraction, structured output, SHA-256-keyed
  caching, source-attributed context, retry / gating around inference,
  and a settings-side connection tester.
- **Brew rating sheet** with half-star ratings, brew log persistence,
  and a rating reminder.
- **Decaf support** — bag field, decaf-aware grind rule, decaf process
  capture, and decaf-aware timer suggestions.

### Added — UI & platform

- **Material 3 Expressive theme**, hero `displayLarge` timer
  typography, shape tokens, spring-physics navigation transitions, and
  expressive motion on sheets, the log, and the bag list.
- **`LoadingIndicator`** in place of indeterminate spinners.
- **Liquid Pill** brew visualization (replacing the older brewer
  diagram) with steel valve, blue glass, and refined depth.
- **Full Czech (cs) localization** alongside English; ~200 string
  resources, unified bag terminology, "bloom" loanword used in Czech,
  CS grammar polish.
- **GitHub Pages landing site** under `docs/`.
- **Bilingual privacy policy** (later consolidated to English only).
- **Play Asset Delivery** wiring for AI model distribution.

### Added — Engineering

- **Room persistence** with entities, DAOs, and forward migrations
  through schema v15; non-destructive migration policy plus a
  `v14 → v15` migration test.
- **Detekt** + **JaCoCo** static analysis and coverage.
- **Bilingual translation conventions** documented for Copilots.
- **Auto Backup** restricted to exclude bag photos and scan telemetry.
- **Modular nav stack** with lambda callbacks in place of
  `NavController` parameter passing.

### Fixed

- Bloom timer resumes after pause; bloom alert guard; bloom auto-advance
  on the noisy path disabled.
- Brew log feedback loss; favorite spelling; orientation lock during
  brewing; screen kept on; session state reset on a new brew.
- Filter / grinder selections preserved across back navigation; method
  selections preserved on back; method overrides reset when switching
  method.
- Calculator ratio syncs into the brew flow; calculator keyboard pinned
  to the bottom of the screen and given looser spacing on small phones.
- Slider max bounded by brewer capacity instead of brew size.
- ToneGenerator leak, FAB dismiss, color parsing crash, and four
  other logic bugs surfaced by audit.
- Camera freeze during AI scanning; threading cleanup.
- EXIF rotation applied to all photo previews.
- Accessibility: 48 dp touch targets on all `IconButton`s, content
  descriptions, heading semantics, flexible labels, drift feedback.
- Bottom-sheet dismissal blocked by `confirmValueChange`.
- Stale brew state on back navigation guarded with `BackHandler`.
- Transient UI state preserved across config changes via
  `rememberSaveable`.
- Quick brew toggle now actually skips `GrindPrep`.
- Bag selection visible end-to-end; warnings surface before bloom.
- Manifest: corrected Mindlayer service permission name; added
  missing `BIND_ML_SERVICE` permission.

### Removed (pre-1.0 cleanup)

- Legacy phase system, dead `TasteFeedback` / `Result` routes,
  dead QR link explorer card, duplicate Cup picker entry, dead
  legacy escalation config, and unused `AmountStrengthScreen` preview.
- Background timer & rating-reminder services in favour of
  in-process state and `WorkManager` where appropriate.

[Unreleased]: https://github.com/adsamcik/StarlitCoffee/compare/v1.7.0...HEAD
[1.7.0]: https://github.com/adsamcik/StarlitCoffee/compare/v1.6.0...v1.7.0
[1.6.0]: https://github.com/adsamcik/StarlitCoffee/compare/v1.5.0...v1.6.0
[1.5.0]: https://github.com/adsamcik/StarlitCoffee/compare/v1.4.0...v1.5.0
[1.4.0]: https://github.com/adsamcik/StarlitCoffee/compare/v1.2.0...v1.4.0
[1.2.0]: https://github.com/adsamcik/StarlitCoffee/compare/v1.1.0...v1.2.0
[1.1.0]: https://github.com/adsamcik/StarlitCoffee/compare/v1.0.0...v1.1.0
[1.0.0]: https://github.com/adsamcik/StarlitCoffee/releases/tag/v1.0.0
