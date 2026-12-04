<!-- context-init:version:3.1.0 -->
<!-- context-init:generated:2026-05-02T09:24:05+02:00 -->

# Starlit Coffee

<!-- context-init:managed -->
Android coffee companion for planning, timing, logging, and improving brews. The app is Pulsar-first, but supports multiple brew methods, calculator-driven dose/water setup, bag inventory scanning, brew logs, rating reminders, and experimental LLM-assisted scan analysis.

Follow [AGENTS.md](../AGENTS.md) for product and engineering standards. For implementation context, see `.github/context/ARCHITECTURE.md`, `.github/context/PATTERNS.md`, and `.github/context/DEVELOPMENT.md`. Verify dated summaries against the owning code and configuration.

## Tech Stack

<!-- context-init:managed -->
Use the [version catalog](../gradle/libs.versions.toml), [Gradle wrapper configuration](../gradle/wrapper/gradle-wrapper.properties), and [app build configuration](../app/build.gradle.kts) for current dependency versions, toolchain, and Android API support.

## Architecture Rules

<!-- context-init:managed -->
| Area | Rule |
|------|------|
| Entry point | `MainActivity` calls `enableEdgeToEdge()` and hosts `StarlitNavHost()` inside `StarlitCoffeeTheme`. |
| Navigation | Use `@Serializable` route objects from `Routes.kt`; never navigate with raw strings. |
| ViewModels | Keep app/brew state in `BrewViewModel`, calculator state in `CalculatorViewModel`, and live scan session state in nav-scoped `LiveScanViewModel`. |
| Persistence | Use repositories over Room DAOs; update migrations and exported schemas when changing DB entities. |
| DI | No DI framework yet; factories/manual wiring are intentional. Do not add ad-hoc service locators. |
| UI state | Composables may use `remember` for ephemeral UI only; brew data belongs in ViewModels. |

## Patterns to Follow

<!-- context-init:managed -->
- **StateFlow:** private mutable flow + public read-only flow (`_uiState` -> `uiState`); use `.update { it.copy(...) }` for derived mutations.
- **Compose screens:** collect state with `collectAsStateWithLifecycle()`, receive navigation callbacks, and use `MaterialTheme` colors/typography.
- **Calculator:** `CalculatorViewModel` owns token input; sync derived ratio/dose into `BrewViewModel` immediately before save/start actions.
- **Brew math:** keep deterministic brew calculations in `domain/BrewCalculator.kt`; `BrewViewModel.recalculate()` wires app-specific state around it.
- **Scanning:** Follow the [user-owned draft contract](../docs/adr/0004-user-owned-label-recognition-drafts.md) for still-photo review and save. AI integration and live AI tests require at least 8 GB of kernel-reported device RAM. Keep bundled recognition and manual entry available when optional Mindlayer enrichment is unavailable.
- **Localization:** Maintain aggregate resource parity for every supported locale and follow the [translation guide](instructions/translations.instructions.md).

## Domain Knowledge

<!-- context-init:managed -->
- Pulsar's standard calculator default is **1:17**. Exact recipes retain their own sourced quantities and ratio basis.
- Pulsar filters are paper, 19K metal, and 40K metal; `FilterType` is meaningful only for Pulsar UI state.
- Grind recommendations are optional. Preserve the [published starting point or range](../docs/grinder-support.md), hardware variant, and setting notation.
- `StrengthPreset.ratioOffset` is `Int`: LIGHT=+1, BALANCED=0, STRONG=-1.
- `BrewMethod` enum entries own method defaults: ratio, bloom, pulses, temp, time, capacity, absorption, and grind descriptor.
- Decaf brews adjust target time and may inherit decaf state from the selected coffee bag unless manually overridden.

## Build & Test

<!-- context-init:managed -->
| Task | Command |
|------|---------|
| Debug build | `.\gradlew.bat assembleDebug` |
| Unit tests | `.\gradlew.bat testDebugUnitTest` |
| Detekt | `.\gradlew.bat detekt` |
| Install debug | `.\gradlew.bat installDebug` |
| Push scan test images | `.\gradlew.bat pushTestImages` |
| Instrumented tests | `.\gradlew.bat connectedDebugAndroidTest` |

## Do NOT

<!-- context-init:managed -->
- Do not overwrite unrelated dirty worktree changes; this repo often has parallel edits.
- Do not hardcode string routes, Pulsar ratio 1:16, or exact grinder settings.
- Do not bypass repositories for Room access from UI or ViewModels.
- Do not add broad silent fallbacks; log/surface failures consistently.
- Do not auto-save live scan results without user review.
- Do not put source-only strings directly in UI; use resources.

<!-- context-init:user-content-below -->

## On-Device Work (Android Emulator MCP)

For any task that requires a running device or emulator — installing the app, launching it, UI verification, instrumented tests, reproducing bugs, reading logcat/crashes, or simulating GPS/network/battery — use the **`android-emulator-mcp`** MCP server instead of driving `adb`/`emulator` by hand.

- **Claim first.** Call `android_list_devices`, then `android_claim_device` (or `android_await_device` if it's busy) before any device-touching action. The claim token is auto-applied for the rest of the session.
- **Never start emulators yourself.** Claiming a defined-but-stopped AVD by name launches and boots it transparently.
- **Drive the device through the MCP tools** (install, launch, tap/swipe/type, screenshot, `android_get_all_text`, `android_get_current_activity`, `android_get_logcat`, `android_detect_crash`, etc.) rather than raw shell commands. Any direct `adb -s <device>` you do run must come after a successful claim.
- **Release when done** with `android_release_device` so other agents can use the device.
- Gradle commands (`installDebug`, `connectedDebugAndroidTest`, etc.) still run from the shell, but use a claimed device for the install/run target and verify results through the MCP tools.
