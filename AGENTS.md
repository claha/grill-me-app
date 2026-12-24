# Grill Me

**Grill Me — Talk it through** is a voice-first Android interview app that grills the user about anything: a workday debrief, years of work history, a home renovation, a decision, even what to eat for dinner.

## Core flow

1. The user speaks freely about a subject; audio is transcribed on-device with local whisper.cpp STT (no cloud speech, no Hex app dependency).
2. An AI interviewer follows Matt Pocock's grilling skill directly (design tree, whole current frontier in rounds, recommended answers) and returns each round in a structured format.
3. The app presents the round's questions one at a time. Answers stay local until the round is complete (or the user forces send), then all go in one LLM request to preserve tokens.
4. The user can finish with a subject-aware final summary.
5. Conversations autosave as app-private JSON as they go. A Saved interviews screen supports reopen/resume, delete, and Markdown export via the Android share sheet.

## MVP scope and decisions

- **Voice-only.** Out of scope for v1: text editing, redo, TTS, tools/websearch, cloud sync, accounts, extra inference engines.
- **Package/app ID:** `com.claha.grillme`.
- **Stack:** Kotlin, Jetpack Compose, Material 3; minSdk 24 (Android 7.0), compile/target 37.
- **Inference:** OpenAI-compatible chat completions first, behind a planned provider-neutral `InferenceEngine` seam. Possible later engines: Ollama-native, Anthropic Messages API, on-device (e.g. Gemma 4:e2b).
- **Distribution:** direct APK/internal installs; not Google Play initially.
- **Dev environment (planned):** Nix flake + Gradle + Android SDK/NDK/CMake.
- **Third-party code:** whisper.cpp JNI and patches are vendored from Hex (MIT); Matt Pocock's grilling skill is bundled. Keep the MIT attribution for both.
- **Visual direction:** clean editorial "cue sheet" feel; cobalt/porcelain/ochre palette; bundled Instrument Serif + Space Grotesk fonts.

## Domain vocabulary

- **Session**: one saved interview conversation.
- **Round**: one model reply containing the whole currently answerable frontier of follow-up questions.
- **Frontier**: questions ready to ask now, without depending on unanswered questions.
- **Question / Recommended answer**: one prompt in a round, plus the interviewer's recommendation.
- **Transcript (raw / cleaned)**: local STT output. Raw is the source of truth; cleaned is deterministic Hex cleanup.
- **Inference engine**: provider-neutral LLM backend seam (OpenAI-compatible first).
- **Summary**: subject-aware final artifact generated when the user finishes.

## Agent skills

### Issue tracker

GitHub Issues on `claha/grill-me-app`, via the `gh` CLI; external PRs are not a request surface. See `docs/agents/issue-tracker.md`.

### Triage labels

The five default labels: `needs-triage`, `needs-info`, `ready-for-agent`, `ready-for-human`, `wontfix`. See `docs/agents/triage-labels.md`.

### Domain docs

Single-context: root `GLOSSARY.md` and `docs/adr/`. See `docs/agents/domain.md`.
