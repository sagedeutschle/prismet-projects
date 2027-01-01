# Settlers Creed for itch.io

[Play the free browser edition](https://gtrktscrb.itch.io/settlers-creed) · [Project overview](https://prismet.xyz/work/shorepact.html)

This is the offline browser interface and session manager from the November 29, 2026 source snapshot. It handles the tutorial, bot turns, saved games, results and rematches. The release tooling builds a self-contained HTML5 package and checks its contents and network dependencies.

The interface needs a separate HexTable Crossplay WebBundle for the rules engine, renderer, artwork and audio. These files are excluded here. The fixture-based packaging checks work independently with Node.js 22 or later and Python 3.

```sh
node tests/build.test.mjs
```

With an existing WebBundle, run the session tests and build the 0.4.1 edition from this directory.

```sh
export SHOREPACT_WEBBUNDLE=/path/to/HexTable/Crossplay/WebBundle
node tests/session.test.mjs
node tools/build.mjs --webbundle "$SHOREPACT_WEBBUNDLE" --version 0.4.1
```

The development session stub stays out of the shipping build. Set `PLAYWRIGHT_CORE_PATH` and `CHROMIUM_EXECUTABLE_PATH` to override the smoke test's local defaults.
