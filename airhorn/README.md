# Airhorn

A quick Electron app: one big red button, one loud airhorn.

- **Target:** macOS (MBP). Plain Electron desktop app.
- **Sound:** a real air-horn recording (`airhorn.mp3`, ~2.1s) in the original app.
- **Controls:** click the button (or press <kbd>Space</kbd>) for a blast. Mash it — presses overlap.

## Run

From this folder, run `npm ci` and then `npm start`. The original button markup, styles and audio are included. Start with a low volume, since repeated presses overlap.

## Original sound credit

`airhorn.mp3` is **"Air Horn" by Mike Koenig**, licensed [CC BY 3.0](https://creativecommons.org/licenses/by/3.0/), downloaded
from [SoundBible](https://soundbible.com/1542-Air-Horn.html). If this app is ever
distributed, keep that attribution.

To swap in a different clip, just replace `airhorn.mp3` (any browser-playable
format works — update the `SRC` constant in `renderer.js` if you change the name).
