# The Borrowed Sea • browser tests

These four scripts come from the 14 December 2026 test run. The recovered files did not include the game source or standalone HTML. All four passed `node --check`. The gameplay tests require a separate game checkout.

- Run `node sea-mirror.cjs` from a checkout containing `src/game.js` and `src/bot.js` for deterministic bot matches.
- The other checks use Node.js, Playwright and Chromium. Run them from a folder containing `The Borrowed Sea.html`. Set `CHROME_BIN` if you use your own browser executable.
- `sea-check.cjs` covers narrow screens, trading, undo, reloading and handoff between players. `sea-finish.cjs` covers results and starting a new game. `history.cjs` reproduces a historical issue with duplicate controls and expects that behavior.

The browser checks write screenshots beside the scripts.
