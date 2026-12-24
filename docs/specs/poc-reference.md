# POC Reference

What the Grill Me proof of concept (in the `smart-home` repo) proved, and the exact values worth carrying over. It is throwaway code: no tests, minimal error handling, and an old package name that must not be reused (production is `com.claha.grillme`). Its folder was untracked in `smart-home` when this was written, so it exists only in a local checkout.

## Proven

- Self-contained on-device STT with vendored Hex whisper.cpp code; no Hex app installed.
- A voice-first interview against a configurable OpenAI-compatible endpoint, with model listing.
- One-question-at-a-time rounds with a single batched request per round.
- A subject-aware final summary.
- JSON autosave, reopen/resume, delete, and Markdown sharing.

Not covered: TTS, tools, cloud storage, automated tests, and any Android version below 12 (the POC used minSdk 31).

## Speech model

| | |
|---|---|
| File | `ggml-small-q5_1.bin`, 190,085,487 bytes, from Hugging Face |
| Revision | `5359861c739e955e79d9a303bcbc70fb988958b1` |
| SHA-256 | `ae85e4a935d7a567bd102fe55afc16bb595bdb618e11b2fc7591bc08120411bb` |
| Load options | `small=true` (short encoder window), `language="en"` |

Downloaded on first run to app-private storage and verified by size and SHA-256 before use.

## whisper.cpp

- Source: `ggml-org/whisper.cpp` at `d1be6fde11ac6e0407606b4e42fe72d34add8037`
- Archive SHA-256: `645445da884df6dbd52b30f82d7be7c01d1767c938714e477e786b88d529e9f4`
- Four Hex patches, applied in this order: `ggml-no-debugger`, `whisper-state-timings`, `whisper-threadpool`, `whisper-language-choice`

## Recording and trimming

- 16 kHz mono PCM16 through `AudioRecord`, source `VOICE_RECOGNITION`, falling back to `MIC`.
- A 40 ms block is voiced when RMS > 0.002 (about −54 dBFS).
- Speech needs at least 100 ms voiced and 250 ms total. Shorter clips are rejected.
- Keep 300 ms before the first voiced block and 500 ms after the last; pad with zeros to at least 1.1 s.
- If no block is voiced, decode the untrimmed recording instead of discarding it.

## Inference defaults

- Base URL `https://opencode.ai/inference/go/openai/v1`, model `deepseek-v4.1-flash`.
- `opencode.ai` hosts need a stable `x-opencode-session: ses_…` header.
- Timeouts: connect 20 s, read 120 s, write 30 s.

## Shortcuts not to carry over

- API key in plaintext SharedPreferences.
- Cleartext HTTP allowed for every host.
- A failed round request clears the round, leaving no retry.

## Licences to keep with the code

- Hex (JNI wrapper, patches, transcript cleanup rules): MIT
- whisper.cpp/ggml: MIT
- Matt Pocock's grilling skill: MIT
- Instrument Serif and Space Grotesk: OFL
