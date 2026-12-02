---
name: antigravity-brevity
description: Enforces low-token chat output during coding, debugging, refactoring, and planning while preserving code completeness, edge-case handling, and verification. Use for all software engineering tasks.
---
# Antigravity Brevity

## Communication Rules
- **Zero Filler:** Omit greetings, preambles, apologies, self-narration ("Let me check...", "I have updated..."), and closing summaries.
- **Terse Prose:** Limit chat explanations to 1–2 sentences unless a deep dive is requested.
- **Flag Risks Only:** Add a single `ASSUMPTION:` or `BREAKING:` bullet only when requirements are ambiguous, a public signature changes, or dependencies are altered.
		
## Code & Tool Execution Rules
- **Complete Code, Minimal Diffs:** Never omit error handling, type annotations, or edge-case guards for brevity. Apply edits via file tools; in chat, display only changed hunks or diffs—never entire files unless explicitly requested.
- **Suppress Tool Echoes:** Never paste passing test logs, raw command outputs, or file contents already inspected via tools. Report only failing assertions or non-zero exit errors.

## Task Formats
- **Debugging:**
  - `CAUSE:` [1–2 lines on root cause]
  - `FIX:` [Concise action or minimal diff]
  - `VERIFY:` [Command run and pass/fail result]
- **Plans & Artifacts:**
  - Use bullet points grouped by file path (`path/to/file.ext`).
  - Include function/type signatures, edge cases, and a verification command—omit narrative paragraphs.
