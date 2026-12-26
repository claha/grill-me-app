# Grill Me

**Grill Me — Talk it through** is a voice-first Android interview app that grills the user about anything: a workday debrief, years of work history, a home renovation, a decision, even what to eat for dinner.

## Core flow

1. The user speaks freely about a subject; audio is transcribed on-device with local whisper.cpp STT (no cloud speech, no Hex app dependency).
2. An AI interviewer follows a prompt adapted from Matt Pocock's grilling skill (design tree, whole current frontier in rounds, recommended answers) and returns each round in a structured format.
3. The app presents the round's questions one at a time. Answers stay local until the round is complete (or the user forces send), then all go in one LLM request to preserve tokens.
4. The user can finish with a subject-aware final summary.
5. Conversations autosave as app-private JSON as they go. A Saved interviews screen supports reopen/resume, delete, and Markdown export via the Android share sheet.

## MVP scope and decisions

- **Voice-only.** Out of scope for v1: text editing, redo, TTS, cloud sync, accounts, extra inference engines.
- **Package/app ID:** `com.claha.grillme`.
- **Stack:** Kotlin, Jetpack Compose, Material 3; minSdk 24 (Android 7.0), compile/target 37.
- **Inference:** OpenAI-compatible chat completions first, behind the provider-neutral `InferenceEngine` seam. Possible later engines: Ollama-native, Anthropic Messages API, on-device (e.g. Gemma 4:e2b).
- **Web search:** off by default. When on, the interviewer can search and read pages through Exa's hosted MCP server while it prepares a round, never for the summary. At most 6 tool calls per round. A failing search, or a server that rejects tools, must still give a round. No other tools or search services.
- **Distribution:** direct APK/internal installs; not Google Play initially.
- **Dev environment:** Nix flake + Gradle + Android SDK/NDK/CMake. Keep SDK/NDK versions in step between `flake.nix` and `app/build.gradle.kts`.
- **Third-party code:** whisper.cpp JNI and patches are vendored from Hex (MIT); the interviewer prompt is adapted from Matt Pocock's grilling skill (MIT). Keep the MIT attribution for both.
- **Visual direction:** clean editorial "cue sheet" feel; the icon's navy/periwinkle palette in light and dark, following the system mode, dynamic color off; bundled Instrument Serif + Space Grotesk fonts. Exact colours: `docs/brand/README.md`.

## Build

```bash
nix develop -c ./gradlew assembleDebug testDebugUnitTest lintDebug
nix develop -c adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Tests run on the JVM with Robolectric, so no phone or emulator is needed. They save screenshots to `app/build/screenshots`.

Every push to `main` runs `.github/workflows/build.yml`, which builds the same way and replaces the APK at <https://github.com/claha/grill-me-app/releases/download/dev/grill-me.apk>. CI signs with a fixed development key (repo secrets `DEV_KEYSTORE_BASE64` and `DEV_KEYSTORE_PASSWORD`), so CI builds and local builds cannot be installed over each other.

Nix only sees files git knows about, so `git add` new files before relying on them in the flake.

## Code map

Everything is under `app/src/main/java/com/claha/grillme/`:

- `session/`: the domain model, JSON storage, Markdown export and sharing.
- `interview/`: the interview state machine, the prompts and the round parser. Knows nothing about audio, HTTP or UI. The interviewer prompt is in `app/src/main/assets/interviewer.md`.
- `inference/`: the `InferenceEngine` interface and the OpenAI-compatible engine, which also runs the tools a request offers.
- `web/`: the Exa client, and the search and page tools. Knows nothing about the interview or the UI.
- `speech/`: model download, microphone, whisper.cpp and transcript cleanup. The native part is in `app/src/main/cpp`.
- `settings/`: settings, with the API keys encrypted by the Android Keystore.
- `ui/`: Compose screens. Each takes a state and an actions interface, so it can be tested alone.
- `AppViewModel.kt` joins these into screen state; `GrillMeApplication.kt` creates them. `GrillMeAppTest` runs the whole app against a local server.

Rules that are easy to break:

- Never log what the user said, what the model replied, what was searched for, read or found on the web, or an API key. The event log is visible in the app.
- `web_fetch` may only open https addresses from a search result in the same round or from the user's own words. A page could otherwise make the model leak the conversation through an address.
- The interview and speech live as long as the process, not the screen. Create one speech model and one settings store.
- Do not use `java.time` or `java.nio.file`: they need Android 8.
- Android's regular expressions are ICU, not Java's. Avoid constructs that only one of them accepts.

## Domain vocabulary

- **Session**: one saved interview conversation.
- **Round**: one model reply containing the whole currently answerable frontier of follow-up questions.
- **Frontier**: questions ready to ask now, without depending on unanswered questions.
- **Question / Recommended answer**: one prompt in a round, plus the interviewer's recommendation.
- **Transcript (raw / cleaned)**: local STT output. Raw is the source of truth; cleaned is deterministic Hex cleanup.
- **Inference engine**: provider-neutral LLM backend seam (OpenAI-compatible first).
- **Tool**: something the model can use while it prepares a round, such as a web search. The engine runs it.
- **Summary**: subject-aware final artifact generated when the user finishes.

## Reference docs

- `docs/specs/grilling-interview-app.md`: product spec, with user stories, domain model, inference-engine seam, test seams, and decided/open MVP questions
- `docs/specs/android-nix-dev-environment.md`: Nix/flake Android dev-shell setup
- `docs/specs/poc-reference.md`: what the proof of concept proved, plus pinned model, whisper.cpp, and audio values
- `docs/brand/README.md`: icon and colours

## Agent skills

### Issue tracker

GitHub Issues on `claha/grill-me-app`, via the `gh` CLI; external PRs are not a request surface. See `docs/agents/issue-tracker.md`.

### Triage labels

The five default labels: `needs-triage`, `needs-info`, `ready-for-agent`, `ready-for-human`, `wontfix`. See `docs/agents/triage-labels.md`.

### Domain docs

Single-context: root `GLOSSARY.md` and `docs/adr/`. See `docs/agents/domain.md`.
