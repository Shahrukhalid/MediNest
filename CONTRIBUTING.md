# Contributing to MediNest

## Owner rules (strict)
1. **Owner:** @Shahrukhalid owns this repo. All PRs need owner approval (see `.github/CODEOWNERS`).
2. **No direct pushes to `main`.** Work on a branch, open a PR.
3. **No AI attribution.** Commits must NOT contain AI co-authors or trailers
   (Claude, Codex, Copilot, Antigravity, Gemini, ChatGPT, Cursor, etc.).
   - No `Co-Authored-By:` lines for AI tools.
   - No "Generated with ..." lines in commits or PR descriptions.
   - Commit author must be your own name and email.
4. Run `git config core.hooksPath .githooks` once after cloning; the hook blocks AI trailers locally.
   CI checks every PR as well.
