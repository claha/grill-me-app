# Grill Me — Product Spec (draft)

> Migrated on 2026-12-24 from the Grill Me proof of concept in the `smart-home` repo. "The POC" below means that prototype. The MVP is now built in this repo. Where the text below and the **MVP readiness decisions** at the end differ, the MVP decisions win, and the code wins over layout details taken from the POC. See also [POC reference](poc-reference.md), [dev environment](android-nix-dev-environment.md) and [brand](../brand/README.md).

## Problem Statement

The user wants to talk out loud about anything — a workday debrief, several years of work history from a todo list, an ongoing garage renovation, a technical decision, or even what to eat for dinner — and be interviewed back by an AI that draws out the missing details. Existing desktop setups (Hex dictation plus an OpenCode grilling skill) work well at the computer, but they depend on a particular desktop stack, are awkward for phone-first capture, and leave the interview experience, storage, and tool access tied to that environment.

On mobile, a long reply from the model containing many questions at once is hard to read and answer while speaking: the user has to scroll back and forth. Repeatedly sending each answer back to the model would also waste tokens. The user needs a native, voice-first grilling app that makes the interview feel conversational, accepts voice answers without a text-editing step, batches LLM calls per round, follows the method of Matt's grilling skill, and can later support different storage backends, optional TTS, and tool-augmented follow-ups.

## Solution

An Android app focused on a **general voice-first grilling interview loop**, usable with any OpenAI-compatible chat completions endpoint (defaulting to OpenCode Go) and local on-device speech-to-text:

- The user starts a session by talking freely. Speech is transcribed locally and submitted automatically when transcription finishes — no editable draft and no manual send-answer step.
- The interviewer prompt is written for this app and **adapted from Matt's grilling skill**: it keeps the skill's method and drops what assumes a coding agent. The model returns the **whole current frontier** in one reply, with **no limit on the number of questions** and with its recommended answer for each.
- The app parses the reply into a round and asks **one question at a time**, with progress (`QUESTION 1 OF N`), a round dictation button, skip, and force-send. When every question in the round is answered/skipped — or the user forces a send — all answers are sent to the model in **one request**, preserving token savings and grilling-skill rounds.
- Recording shows a small animated wave driven by input level; transcription shows a small spinner. There is no live provisional transcript preview.
- Sessions can end with a model-generated final summary shaped to the subject (workday debrief, multi-year history, project/renovation log, etc.).
- Settings let the user configure the OpenAI-compatible endpoint, API key (persisted and removable), and model (with model discovery from the endpoint), and turn on web search.
- Production direction: inference sits behind a provider-agnostic **engine abstraction** so the app can add other backend types later — OpenAI-compatible (first), Ollama-native, Anthropic Messages API, or on-device local inference such as Gemma 4:e2b — without coupling the interview/round/session engine to one HTTP client.
- The app preserves raw transcripts separately from deterministic cleaned transcripts, autosaves every session to app-private JSON storage as the interview progresses, and lets the user reopen, share as Markdown, or delete saved interviews from a Saved interviews screen. It is designed for future storage exports (SAF folder/Obsidian, other backends), optional TTS, and an optional OpenCode-backed mode.

## User Stories

1. As a user, I want to start a session by speaking about whatever is on my mind, so that the app adapts to my subject instead of forcing a daily-log template.
2. As a user, I want the app to infer from my opening monologue whether I am doing a workday debrief, documenting years of work, logging a garage renovation, making a decision, or asking about dinner, so that the follow-up questions fit my context.
3. As a user, I want recording to start/stop with one tap on a round phone button, so that capturing a thought is fast and obvious.
4. As a user, I want a small animated wave while recording, so that I know audio is being captured and can see roughly how loud I am.
5. As a user, I want a small spinner/indicator while transcribing, so that I know on-device recognition is working.
6. As a user, I want speech recognition to run on-device, so that my voice works without sending audio to a cloud STT provider and works without the homelab.
7. As a user, I want quiet speech to still transcribe instead of being discarded as "no speech", so that I can capture sessions without speaking loudly.
8. As a user, I want clear feedback for too-short recordings and genuinely empty transcripts, so that I know whether to retry.
9. As a user, I want the app to be voice-only with no text-editing step, so that when transcription finishes the transcript is sent automatically without extra taps.
10. As a user, I want my opening monologue submitted as soon as transcription finishes, so that the interviewer can start grilling immediately.
11. As a user, I want my answer to the current round question stored locally and the app to advance automatically, so that I can answer the round by voice without waiting for LLM round-trips.
12. As a user, I want the raw transcript preserved separately from the cleaned transcript, so that my actual words remain available even after deterministic cleanup.
13. As a user, I want a deterministic cleaned version of the raw transcript available and toggleable for display, so that filler words and spoken punctuation can be polished without an LLM.
14. As a user, I want the interviewer to wait for my opening monologue and then ask follow-up questions grounded in what I actually said, so that the interview does not feel like a generic questionnaire.
15. As a user, I want the interviewer to use a prompt adapted from Matt's grilling skill, so that I get its design-tree/frontier/round behavior in a conversation about any subject, not only a coding project.
16. As a user, I want unlimited questions per round (whatever the whole current frontier contains), so that the interviewer can ask everything answerable now without an artificial cap.
17. As a user, I want the model to return all frontier questions for a round in one reply, so that I do not pay for a separate LLM request per question.
18. As a user, I want the app to show one question at a time from that reply with progress (`Question 1 of N`), so that I do not have to scroll through and re-read many questions at once.
19. As a user, I want to see the interviewer's recommended answer under the question, so that I can accept it quickly or react to it.
20. As a user, I want each round question answered by voice, so that I do not have to type on a phone.
21. As a user, I want to move to the next question automatically after an answer, so that the interview keeps flowing one step at a time.
22. *(Deferred, not in the MVP)* As a user, I want to go back to an earlier question in the current round and re-record its answer before sending, so that I can correct mistakes after seeing later questions.
23. As a user, I want to skip a question ("no more details"), so that the interview drops that thread and moves on.
24. As a user, I want the round to be sent automatically once all questions are answered or skipped, so that I do not need an extra tap in the common case.
25. As a user, I want a "Send round" action at any point, so that I can stop answering remaining questions and send what I have.
26. As a user, I want unanswered questions in a forced send to be clearly marked as skipped to the model, so that the next round does not repeat the same questions.
27. As a user, I want all answers for a round sent in one combined LLM request, so that token usage stays efficient.
28. As a user, I want the conversation UI to show completed rounds (interviewer questions and my answers) as bubbles, so that I can read the session afterward like a conversation.
29. As a user, I want a toggle between raw and cleaned display for my messages, so that I can inspect what was originally said versus the polished text.
30. As a user, I want the interviewer's round format to be structured plain text so the app can reliably split it into one-question-at-a-time cards, including multi-line question bodies and recommended answers.
31. As a user, I want the model to reply `NO_MORE_QUESTIONS` when the frontier is empty, so that the interview can conclude naturally.
32. As a user, I want the interviewer to follow the grilling skill's rules: ask the whole currently answerable frontier in rounds, not dependent questions prematurely, and wait for answers before the next round.
33. As a user, I want the interviewer to treat finding facts as its own job rather than asking me for things it could look up (when web search is on), while decisions remain mine.
34. As a user, I want the final summary to be grounded in the conversation and shaped to my subject, so that I leave with a useful artifact.
35. As a user, I want any answered questions from an unsent round committed before the final summary, so that my last answers are not dropped.
36. As a user, I want to start a new interview cleanly after finishing one, so that previous sessions do not leak into the next.
37. As a user, I want to configure an OpenAI-compatible endpoint base URL with a sensible OpenCode Go default, so that I can use my own inference setup or another compatible provider.
38. As a user, I want the app to append the standard model and chat-completions paths and normalize pasted full URLs, so that small URL variations do not break configuration.
39. As a user, I want to enter an API key that is stored privately in the app and reused across launches, so that I do not re-enter it every session.
40. As a user, I want to remove the stored API key, so that I can revoke local access or switch accounts.
41. As a user, I want the API key masked in the settings UI, so that it is not exposed shoulder-surfing.
42. As a user, I want to configure the model name manually, so that I can use models not listed by discovery.
43. As a user, I want to fetch available models from the endpoint when an endpoint and key are present, so that I can choose rather than remember model ids.
44. As a user, I want fetched models presented in a picker and to see fetch errors clearly, so that misconfiguration is diagnosable.
45. As a user, I want OpenCode Go session headers handled automatically, so that my subscription endpoint works reliably.
46. As a user, I want HTTP/API errors shown as conversation notices rather than silent failures, so that I know when a request failed and why.
47. As a user, I want the UI to show when the interviewer is thinking, so that I understand why controls are temporarily disabled.
48. As a user, I want recording and sending controls disabled while an LLM call is in flight, so that I do not accidentally start overlapping work.
49. As a user, I want my session (questions, raw/cleaned answers, summaries) persisted locally, so that closing the app or process death does not lose it.
50. As a user, I want to browse previous sessions, so that I can revisit or continue my interview history.
51. As a user, I want to export a session as Markdown, so that I can paste it into notes or an LLM workflow.
52. As a user, I want future storage options such as saving to an Obsidian vault/folder via Android's folder picker or another backend, so that the app fits my note-taking system.
53. As a user, I want optional text-to-speech later for questions and summaries, so that I can listen hands-free while keeping text always visible.
54. As a user, I want to let the interviewer search the web and read pages, so that the interviewer can look up facts it needs instead of asking me.
55. As a user without a homelab/desktop stack, I want the app to work standalone with just an OpenAI-compatible endpoint and local STT, so that the grilling experience is accessible to others.
56. As a user with a homelab/OpenCode setup, I want the app to optionally use that as an engine/tool backend, so that I can reuse my existing skills and integrations.
57. As a developer, I want the whole interviewer prompt, adapted from the grilling skill, to live in one asset, so that I can read and change it in one place without an override block that contradicts it.
58. As a developer, I want the round parser tolerant of multi-line question bodies, recommended answers, arbitrary question counts, and Matt's original emoji format, so that model format drift does not lose content.
59. As a developer, I want the core voice/round/summary loop to work reliably before optional tools/TTS/storage integrations are added, so that scope stays manageable.
60. As a developer, I want the app to reserve seams for TTS and tool/engine backends without building them into the core session logic, so that later additions do not require rewriting the interview engine.
61. As a user, I want to choose an inference engine type (OpenAI-compatible, Ollama, Anthropic, or on-device like Gemma 4:e2b), so that I can use the app with different model backends rather than only one endpoint format.
62. As a user without network access or an API key, I want an eventual on-device inference option, so that interviews can stay fully local and private.
63. As a developer, I want the interview/round/summary engine to depend on a provider-neutral inference-engine interface instead of OpenAI-specific HTTP details, so that adding a provider does not touch session, speech, or UI flow logic.
64. As a developer, I want each engine to expose normalized capabilities (model listing, tools, streaming, local vs remote, API-key requirement) and normalized errors/replies, so that Settings and the interview flow adapt cleanly per backend.

## Implementation Decisions

### Domain model and interview flow

- The product is a **general grilling/interview app**, with no daily-log framing in interviewer prompts or UI labels. Session subjects are inferred from the user’s speech.
- **Product name (production branding):** app name **Grill Me**, subtitle/tagline **Talk it through**, Play Store title **Grill Me: Talk it through** (25 characters, fits the 30-character store title limit). The launcher label is `Grill Me`; the interview top bar shows `Grill Me` and the welcome/opening screen carries `Talk it through.` The name is inspired by Matt Pocock's MIT-licensed grilling skill (attribution/licence kept in app assets); avoid implying official endorsement by Matt.
- Core domain shape (prototype-derived, to be refined):

  ```
  Session
    messages: ordered history of opening monologue, sent rounds, summary
    activeRound: Round?
    generatedTitle: the model's title, if it gave one
  Round
    rawReply: model reply for the round, without its title line
    questions: List<Question> of any length (no min/max cap)
    currentIndex: Int
    answers: Map<Int, RoundAnswer>
  Question
    title, body, recommended
    answerRaw, answerClean
    state: Unanswered | Answered | Skipped
  ```

- Session begins with the **user speaking first**. No model call happens until the opening recording is transcribed.
- **Voice-only auto-send:** there is no editable draft or manual send-answer step. When a recording finishes transcribing, the transcript is committed automatically:
  - opening (or unstructured fallback turn): appended as a user message and sent to the model immediately;
  - during a round: stored as the current question's answer and the UI advances; no LLM call happens between questions.
- **Voice-only UI:** no multiple-segment draft append, no clear-draft action, no text input for answers. There is no **Back** in the MVP: a recorded answer is final. **Skip** marks the current question skipped; **Send round** forces the round to be sent with remaining questions marked skipped; **Done & summarize** commits answered questions from an active round before summarizing.
- **Interviewer prompt = adapted from Matt's grilling skill.** `app/src/main/assets/interviewer.md` is the whole prompt, sent as it is, followed by a paragraph about the web tools when they are on, and the date. It keeps the method of the `grilling` skill from `mattpocock/skills`: the design tree, the whole frontier in one round, a recommended answer for every question, and ending only when the frontier is empty. It drops what assumes a coding agent (filesystem, tools, sub-agents, confirmation before acting) and adds what the app is and how to handle facts only the user knows. One prompt for every subject and no question-count cap. This replaces the earlier decision to ship the skill verbatim.
- **Round return format:**
  - plain text; unlimited questions for the whole current frontier, one reply;
  - `Title: <title>` as the first line of the first reply only;
  - `Q1 — <short title>: <question body>` (body may continue across lines/paragraphs);
  - `Recommended: <recommended answer>` on its own line;
  - blank lines between entries; `NO_MORE_QUESTIONS` when the frontier is empty.
- **Titles come from the model, without extra requests.** The first reply and the summary reply each start with a `Title:` line of 3 to 6 words. The first gives the interview its title and the summary's replaces it, because by then the model knows what the interview was about. `TitledReply` removes the line before the reply is stored, so it is never shown, exported or sent back to the model. It accepts bold and quotation marks, and looks only at the first line that is not blank. A title line in a later round is removed and ignored, and one on a reply that asks nothing is not used. Without a generated title, the opening words are the title. Both are put on one line and shortened to 60 characters.
- **Round parser** is tolerant: supports app format, Matt's original `❓ **Q1** - **Title**: ...` / `➡️ ...` format, markdown bold stripping, `---` separators, multi-line bodies, recommended answers, numbered-line fallback, unlimited questions, and whole-reply fallback as a single question when no structure is found. `NO_MORE_QUESTIONS` clears the round and shows a notice.
- **Delivery UI** shows one question at a time in a card with `QUESTION n OF N`, title, body, and recommended answer. The **Talk/Stop** dictation control is a large circular button.
- A round is sent automatically when all questions are Answered or Skipped, or immediately when the user presses **Send round**. A forced send marks remaining unanswered questions as skipped.
- On send, all question/answer pairs for the round are serialized into **one combined user turn** (`Q1: ...\nA1: ...\n...`; skipped/unanswered become `(skipped)`) and sent in **one chat completions request** with system prompt + prior conversation history. The round reply, without its title line, is appended as the interviewer message at send time so sent rounds read chronologically in the conversation UI.
- **Done & summarize** commits any answered questions from the active round (marking skipped/unanswered ones), sends the summary prompt + conversation history in one request, and displays the result as a Final Summary card. The summary uses facts only and chooses sections fitting the inferred subject.
- **Finish / Done** actions: no more follow-up questions notice from `NO_MORE_QUESTIONS`; `Start interview` / `Start new interview` resets conversation and round state and starts the opening recording flow.
- No TTS in the core iteration. Future TTS sits behind a speaker/output abstraction so it can speak questions/summary without coupling to interview state.
- Every system prompt, for rounds and for the summary, ends with today's date in the phone's time zone, plus the day the interview started if that was an earlier day.
- The interviewer has no tools, except the two web tools when the user turned on web search (see [Web search](#web-search)). The prompt tells the model to use its general knowledge and to say so when it is unsure of a fact that matters.

### Speech-to-text pipeline

- Local STT uses a **vendored Hex Android speech stack** (MIT): JNI wrapper around whisper.cpp plus Hex’s patches (thread-pool reuse, state timings, language choice, no-debugger ggml abort).
- whisper.cpp is pinned upstream revision; built from source via NDK/CMake with arm64-v8a ABI only for the POC.
- Model: `ggml-small-q5_1.bin` (~190 MB), pinned revision + SHA-256, downloaded on first run into app-private storage, verified before use, loaded with short-window tuning and language `en`.
- Capture: 16 kHz mono PCM16 through `AudioRecord` with voice-recognition source fallback to mic.
- **No live preview / no provisional decodes.** While recording, the UI shows a small animated wave (5 bars) driven by the RMS input level; while transcribing, a small circular progress indicator. Recording stops → final full decode runs through whisper.cpp once → transcript auto-submits.
- Silence trimming uses Hex’s SpeechEdges/speechSpan rules with a lowered voiced threshold (−54 dBFS) and safe fallback: if no voiced blocks are detected, final decode uses untrimmed audio; short clips (<250 ms) are rejected; empty final decode reports no speech recognised.
- Raw transcript is the source of truth. Cleaned transcript is derived deterministically using vendored Hex cleanup/formatting rules (SpokenCleanup symbols/counts/clean, SpokenLists, SpokenPunctuation, SpokenText Polished style, LetterCase adapted to English-only). Cleanup failures fall back to raw.
- Answers store both raw and cleaned text; the **Cleaned** switch controls display in sent user bubbles.

### API configuration and transport

- OpenAI-compatible Chat Completions client over HTTP(S):
  - Base URL configurable, default `https://opencode.ai/inference/go/openai/v1`.
  - Normalize trailing slashes and accept pasted full `/chat/completions` or `/models` URLs.
  - `GET /models` fetches model ids; `POST /chat/completions` sends model + messages.
  - Bearer API key when provided; `x-opencode-session` stable session header for `opencode.ai` hosts.
  - Timeouts: connect 20 s, read 120 s, write 30 s.
  - Parse string or content-part array responses; surface HTTP/API error messages.
  - Cleartext HTTP only for servers on the user's own network; HTTPS default. Those servers need no API key.
- Settings persisted in app-private SharedPreferences:
  - endpoint, API key, model, stable OpenCode session id, web search on/off, Exa API key, whether the web search hint is done.
  - API key masked in UI, removable; removal clears memory and prefs.
  - Model discovery auto-fetches after a debounce when endpoint+key are present; manual Fetch Models button and picker; manual model field remains editable.
- Default model: `deepseek-v4.1-flash` (OpenCode Go); changeable.

### Inference engine abstraction (production direction)

The app reaches the model only through the `InferenceEngine` interface. The OpenAI-compatible engine is the only one so far.

- Keep the interview/session/round engine and speech pipeline independent of HTTP/provider-specific DTOs. They should accept an engine interface that sends a normalized request (system prompt + conversation turns + tools, plus future structured-output options) and returns a normalized reply/error.
- Concrete engine implementations behind that seam:
  - **OpenAI-compatible engine (first / current):** configurable base URL + API key + model; covers OpenCode Go, Ollama's OpenAI-compatible mode, llama.cpp/LM Studio/vLLM-compatible servers, etc.
  - **Ollama native engine (future):** use Ollama's native `/api/chat` and model-management APIs if/when native features (local model listing/pulling, streaming, options) matter beyond the OpenAI-compatible shim.
  - **Anthropic engine (future):** Anthropic Messages API specifics (version header, content blocks, tool use, auth), not pretending it is OpenAI Chat Completions.
  - **On-device engine (future):** local inference runtime/model such as Gemma 4:e2b where the engine owns model download/load/availability; no network or API key required. Settings must support local-model state (missing/downloading/loading/ready/error) separately from remote endpoint settings.
- Engine interface/capabilities should expose at least: display name/kind, local vs remote, requires API key, supports model listing, supports tools, supports streaming (future), and availability/model lifecycle where relevant. Settings UI should render fields per selected engine (endpoint/key/model vs local model picker) rather than assuming every engine has a base URL and bearer token.
- Normalize provider responses, error messages, cancellation, and timeouts into common app types so conversation state and user-facing notices do not leak provider-specific shapes.
- Tests use a fake/in-memory engine implementing the same interface; provider-specific clients get their own mock-server tests (existing OpenAI-compatible seam is the first instance).
- Next: add one new engine type at a time (Ollama or on-device first depending on priority; Anthropic when needed). Do not build all providers speculatively.

### UI and platform decisions

- Kotlin + Jetpack Compose single-activity app; minSdk 24, target/compile SDK 37 (the POC used minSdk 31 and built arm64-v8a only).
- Screens: Interview screen (TopAppBar with settings action, welcome card, conversation bubbles, question card with progress/recommended answer, recording wave/transcribing spinner in a tonal status card, round Talk/Stop button, Skip/Send round, Done & summarize, thinking indicator) and Settings screen (TopAppBar with back navigation, section cards for Connection/Model, fetch/picker, remove key, event log).
- **UI follows the `wshobson/agents` `mobile-android-design` skill**:
  - Material 3 theming with branded light/dark schemes that follow the system mode, dynamic color off; `MaterialTheme.colorScheme` roles used throughout; M3 shape scale.
  - TopAppBar on both screens, Card/Surface containers with tonal elevation, FilledTonalButton/OutlinedButton hierarchy, progress indicators in the question card and loading states.
  - Accessibility: content descriptions on icon-only actions, text labels on primary controls, 48dp+ touch targets, contrast via tonal containers.
  - Motion: `AnimatedContent` fade between round questions; status animations (wave/spinner) inside a tonal status card.
- **UX follows the `ceorkm/mobile-app-ui-design` skill**:
  - Thumb reach: primary Talk/Stop dictation button moved up directly below the question card, above the status card and secondary controls, with consistent placement and bottom breathing room; secondary controls (Skip/Send round/Done) sit below it.
  - Empty state: welcome card explains the three-step flow (talk freely → answer one at a time → get summary).
  - Permission rationale dialog explains on-device mic use with Continue / Not now before the system permission prompt; denial leaves the app usable and retryable.
  - Peak-end summary card adds an Interview Complete check badge before the final summary.
  - System back closes Settings (and Settings fields use appropriate keyboard types + IME padding so the keyboard does not cover the focused field); model picker rows meet 48dp touch targets; event log has a helpful empty state; 8/4dp spacing grid and clearer hierarchy.
- **Visual direction follows Anthropic's `frontend-design` skill**:
  - Visual direction: “cue sheet in a recording studio”. The palette is the one in [brand](../brand/README.md), which replaces the POC's porcelain/cobalt/ochre. Dynamic color is off to preserve the app's identity.
  - Typography: bundled OFL fonts — **Instrument Serif** for spoken question/welcome/completion headings, **Space Grotesk** for controls, transcript, and labels; type scale defined in the app theme. Font licenses live in `assets/licenses/`.
  - Layout/copy: removed the all-caps eyebrow/label pattern and most identical rounded-card repetition; welcome state is an editorial left-aligned moment with a small waveform brand mark and sequence rows separated by rules; the question is an outlined card with a serif question body; completion summary is the single bold primary-color moment; status is a plain row; the Talk button sits in a soft halo ring as the memorable recording control; Settings uses plain sections/dividers with the event log in one subtle surface.
  - The MVP starts with the brand palette only: no separate accent for recommended answers or recording. Revisit once it can be seen on a device. Normal recording must not use the Material error roles; show it through the wave, status text and button state.
  - Review fixes: welcome and conversation/question content now scroll inside a weighted area with the status/dictation dock pinned below (works on small screens and large font scales); top app bars use a single title; the spoken question body is the serif display text; Material 3 expanded surface/inverse roles are defined for both themes; window/splash themes have light and night variants; question border/contrast increased; question motion/waveforms respect animator scale; status row uses live-region semantics and the Talk button has explicit accessibility descriptions/visible “Working” state; welcome copy follows actual phase and offers an inline “Open settings” CTA when config is missing; Settings model buttons stack and removing an API key asks for confirmation; message metadata/senders split without middle-dot strings and duplicate question counters are gone.
- Conversation bubbles: interviewer left, user right (Cleaned toggle), final summary card, notices. Auto-scroll to newest content. Sent rounds are added to the conversation when the round is sent.
- Recording status uses a short status line plus animation (wave/listening, spinner/transcribing); no provisional transcript bubble.
- **Session storage & export** (implemented in POC):
  - Canonical store is **app-private JSON** under `filesDir/sessions/<uuid>.json` via `SessionStore`, one file per session with `schemaVersion`, atomic temp-file + rename writes, and tolerant load/list/delete. No storage permissions or SAF required for live saving.
  - **Autosave as you go** after every transcript, question answer/index change, round send/response, notice/error, summary commit/result; active-round state (questions, raw reply, current index, answers) is persisted so an interrupted interview resumes exactly where it left off. The session title is the model's, stored as the optional `generatedTitle`. Without one it is the first user message, and then "Untitled interview".
  - **Saved interviews screen** (top-bar history icon): lists sessions with status (In progress/Finished), message count, and updated time; tapping opens a finished session read-only or resumes an in-progress one; delete asks for confirmation and deleting the current session resets the interview screen; BackHandler returns to the interview.
  - **Markdown export via Android share sheet** (`Session.toMarkdown` + `shareMarkdown`): session transcript (plus open round state if unfinished) as Markdown text, so the user can send it to Drive, Obsidian, notes, or another app. Google Drive integration is intentionally via the system share sheet, not Drive API/OAuth.
  - Settings remain persisted separately in SharedPreferences. App data backup stays off for the POC, so export is the portability path; SAF folder auto-export and other cloud/storage adapters remain future work behind a store/export seam.
- Direct OpenAI-compatible mode remains usable without tools. An optional OpenCode/homelab backend can come later without changing the core round/session engine.

### Web search

The interviewer can search the web and read pages while it prepares a round, for better questions and better founded recommendations.

- **Off by default**, because searches are based on what the user says and go to a third party. Settings has a Web search section with that explanation, the switch and an optional Exa API key. While it is off and setup is complete, the welcome screen mentions it once: **Turn on** opens that section, **Dismiss** ends the hint. The hint never comes back after either being dismissed or web search having been turned on.
- **Service:** Exa's hosted MCP server, `https://mcp.exa.ai/mcp`, called directly with JSON-RPC over HTTP POST. It works without a key at a lower limit. The key is sent only in the `x-api-key` header ([Exa's MCP documentation](https://exa.ai/docs/get-started/exa-mcp)), is stored like the provider's key, and redirects are not followed, so it cannot reach another server.
- **Tools:** `web_search(query)` gives at most 5 results, `web_fetch(url)` one page of at most 10,000 characters. They are offered for rounds only, never for the summary. Requests hold no `tools` when web search is off.
- **Loop:** `InferenceRequest` carries the tools in a provider-neutral form and `OpenAiCompatibleEngine` runs them, so the interview only sees the final reply. At most 6 calls per round, then one last request without tools. The status line says "Looking something up…" while a tool runs.
- **Failures:** a failed search, a 429 or a timeout (20 seconds per call) becomes a short text for the model. If a request with tools gets a 400, 404 or 422, the original request is repeated once without tools and without any results so far. Leaving the interview cancels everything.
- **Safety:** a page can try to make the model leak the conversation through an address. So `web_fetch` only opens `https` addresses that came from a search result in the same round, or that the user said. A spoken `example.com` counts as `https://example.com`. The interviewer's own questions, which are sent along with the answers, do not count as something the user said. Pages are read by Exa, never by the phone.
- **Privacy:** the event log says that a search or page read happened and whether it worked, never the query, address or result. Tool results are not saved in the session.

## Testing Decisions

Good tests assert **external behavior and observable state transitions**, not private implementation details, and never hit real LLM endpoints or audio hardware.

Proposed seams (highest-value first; to be confirmed when grilling the spec):

1. **Interview session engine seam (primary):** pure domain/state-machine layer that takes voice transcripts, round questions from a model interface, skip/force-send/done actions, and exposes session state/messages. Use a fake chat-model transport to test:
   - opening transcript auto-sends and triggers exactly one LLM request
   - model round response parses into any number of questions
   - voice-only auto-commit: answer transcript fills current question and advances; no way to change a recorded answer; Skip skips
   - no LLM calls while answering individual questions
   - single combined request when all answered/skipped or when forced; unanswered marked skipped
   - Done/new-session transitions and answered pending-round commit on Done
   - summary request/response becomes final summary and no pending round leaks
2. **Prompt/round-response parsing seam:** tests for app format and Matt's original emoji format, unlimited questions, multi-paragraph bodies, recommended answers, `---` separators, numbered-line fallback, unstructured whole-reply fallback, `NO_MORE_QUESTIONS`, and the interviewer prompt, adapted from the skill, being used unchanged and holding the important rules (round format, `Recommended:`, `NO_MORE_QUESTIONS`, `(skipped)`, answering by voice).
3. **Transcript formatting and trimming seam:** deterministic cleanup pipeline tests on representative raw transcripts (fillers/self-corrections/spoken punctuation/lists/punctuation/casing); raw vs cleaned retention; SpeechEdges/speechSpan trimming with synthetic blocks and no-voiced-block fallback; too-short and empty-speech handling.
4. **OpenAI-compatible HTTP client seam:** mock HTTP server tests for URL normalization, authorization and OpenCode session headers, `/models` parsing, chat response content forms, non-2xx error extraction, timeouts/network failures.
5. **Settings persistence seam:** save/reload endpoint/key/model, remove-key behavior, default endpoint/model, and opencode session id stability.
6. **Session storage/export seam:** JSON round-trip of messages/questions/answers/active-round state, atomic save/list/load/delete, corrupt/unreadable file tolerance, path/blank-id safety, Markdown rendering (finished and open-round variants), and saved-interviews UI open/delete-confirm/share callbacks with a fake store.
7. **UI seam (Compose/instrumentation later):** one-question-at-a-time rendering with `n of N`, recommended answer display, voice-only controls (Talk/Stop/Skip/Send answers/Done), recording wave and transcribing indicator with a fake engine; manual hardware tests cover mic, permissions, AudioRecord, model download, and whisper.cpp decode.

All of these are JVM tests, with Robolectric where Android or Compose is involved. Speech/audio and LLM calls are replaced at seams in tests; device smoke tests stay manual.

## Out of Scope

- Native iOS, web, or desktop applications
- Text editing of transcripts or editable answer drafts in the core voice-only flow
- Live provisional transcript preview (removed in favor of recording/transcribing animations)
- On-device LLM inference (LLM is via user-configured OpenAI-compatible endpoint; optional remote harness backend is future work)
- Built-in TTS implementation in the core milestone (interface reserved only)
- Other search services, tools other than web search and page reading, and a list of sources in the UI
- Cloud speech-to-text; local whisper.cpp is the STT path
- Obsidian/WebDAV/S3/cloud storage integrations beyond local session persistence and basic export in the near-term
- Full account/auth/multi-user system
- Play Store release engineering, signing, and production CI
- Using or requiring the Hex Android app or its `RecognitionService`
- Store metadata and screenshots

## Further Notes

- This is a working draft synthesized from the POC conversation and updated as the POC diverges. Open decisions to challenge:
  - How should round-response parsing evolve across arbitrary OpenAI-compatible endpoints (structured plain text vs strict JSON)? Current direction: tolerant structured text with Matt's original emoji format also supported.
  - Should auto-export to a persisted SAF folder (local/Obsidian/Drive provider) be added next, or is manual Markdown share enough for now?
  - Should the app support an OpenCode-server/harness mode alongside direct OpenAI-compatible mode, and how much of the OpenCode tool ecosystem should it expose? Web search and page reading are already built in.
  - What TTS path is preferred later: Android system TTS, homelab Piper, or on-device Kokoro?
  - How much session history should be sent to the LLM as rounds grow (full history vs rolling summary) while preserving grilling context and token efficiency?
  - Which second inference engine should be implemented after the OpenAI-compatible abstraction: Ollama-native, Anthropic, or on-device Gemma 4:e2b? What is the preferred local runtime/model packaging for the on-device option?
  - Should the Cleaned toggle remain, or is viewing cleaned text by default plus raw transcript storage enough?
- **MVP readiness decisions:**
  1. **Project/release identity — decided:** standalone public GitHub repo created at **`claha/grill-me-app`** (https://github.com/claha/grill-me-app); production application/package ID **`com.claha.grillme`**; initial distribution is direct APK/sideload/internal, **not Google Play initially** (store publishing can come later). CI is in place. The repo licence and the release signing key are still open.
  2. **Device/platform support — minSdk decided:** **minSdk 24 (Android 7.0)**, matching current AndroidX/Android Studio default for ~99%+ real-device coverage. The code avoids API 26+ calls such as `java.nio.file` and `java.time`, so no desugaring is needed. The MVP is arm64 only and English only, for phones.
  3. **MVP feature boundary:** in v1: voice-only capture, on-device whisper STT, AI follow-up rounds, summary, saved interviews, Markdown share, settings, optional web search. Out for v1: text editing/redo, TTS, other tools, cloud sync, accounts, non-OpenAI-compatible engines, SAF folder export.
  4. **Voice-only vs correction — decided:** MVP has **no edit or redo** of transcripts/answers, so no Back button either; transcripts auto-submit on completion. A correction/redo affordance may be considered later.
  5. **Inference — decided:** the `InferenceEngine` seam with only the OpenAI-compatible engine behind it. The API keys are encrypted with an Android Keystore key. Plain http is refused except on the user's own network.
  6. **Failure and retry — decided:** answers are kept when a request fails, also across a restart, and **Try again** repeats the same request. An interrupted model download resumes; too little storage is reported before downloading.
  7. **Session UX — decided:** the app opens on the welcome screen, which offers **Continue** for the newest unfinished interview. Leaving the app while recording stops the recording and transcribes it. One recording is at most 30 minutes. Storage stays JSON files. No rename or search.
  8. **Export — decided:** the Android share sheet, with cleaned wording. Long interviews are shared as a `.md` file.
  9. **Quality — partly decided:** JVM tests for every seam, and CI that builds, tests and lints. No analytics or crash reporting. Interviews and the API keys are left out of Android backups and device transfer. Still open: versioning, a release signing key, a privacy policy, and which phones to test on.
  10. **Branding assets — icon and palette decided:** see [brand](../brand/README.md). The adaptive icon, splash screen and launcher label are in the app. The open colour questions are listed there.
  - MVP cut, as built: Android arm64, minSdk 24 / compile+target 37, package `com.claha.grillme`, English-only voice capture, on-device whisper model download, OpenAI-compatible engine behind the new engine seam, app-private JSON autosave + Saved interviews list (open/delete/resume) + Markdown share, summary, settings with encrypted API keys, optional web search through Exa; no edit/redo. Defer TTS, other tools, additional engines, SAF folder sync, and cloud APIs.
- Native app argument vs desktop Hex + OpenCode + grilling skill: native app is justified for phone-first voice-only capture, local STT, one-question-at-a-time round UX, storage choices, and accessibility for users without a homelab/desktop stack. It may also optionally integrate with an OpenCode/homelab backend later rather than replacing it.
