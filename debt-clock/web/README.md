# Accessible U.S. Debt Clock — proof of concept

A single self-contained `index.html` that shows live U.S. federal debt figures, built
to demonstrate that a debt clock can be **fully accessible** — readable by screen
readers, keyboards, zoom, and reduced-motion users — while still ticking in real time.

Purpose: a respectful, *showable* demo for the usdebtclock.org makers — proof that
accessibility can be added without touching their data, layout, or message.

## Run it

It's just a static file. Any of these work:

```bash
# from this folder
python3 -m http.server 8765 --bind 0.0.0.0
# then open http://localhost:8765/  (or http://<your-LAN-IP>:8765/ from a phone)
```

Or simply double-click `index.html` to open it in a browser.

## On your phone (same Wi-Fi)

1. Make sure the server above is running on the Mac.
2. On the phone, open `http://<Mac-LAN-IP>:8765/`.
3. iOS: Share → **Add to Home Screen** for an app-style icon (meta tags included).

The LAN IP changes if the network does — regenerate the QR with:
`qrencode -o phone-qr.png -s 12 -m 3 "http://<new-ip>:8765/"`

## Data

- Live gross national debt: U.S. Treasury **"Debt to the Penny"** API
  (free, no key, CORS-enabled, updated each business day).
- Per-second ticking is **interpolation** between daily updates — an estimate,
  like every debt clock. Honest "as of" date is always shown.
- Per-citizen / per-taxpayer use labelled population & taxpayer **estimates**
  (see `CONFIG` in `index.html`) — easy to swap for a live Census/IRS source.

## Accessibility features (the point)

- Real semantic HTML; every number is text, not a graphic.
- One **polite `aria-live` region** announces a digestible summary on a slow
  cadence + a **"Read current values"** button — screen readers are never spammed
  by per-second ticks (the visual digits are `aria-hidden`).
- **`prefers-reduced-motion`** respected, plus a manual **Pause motion** toggle.
- High contrast, scalable `rem` text (survives 200%+ zoom), full keyboard
  operability, visible focus, skip link, plain-language spoken number forms.
- Graceful offline fallback — a labelled estimate, never a silent wrong number.

## Later: integration with Kaleidoscope

Kept dependency-free and unit-structured (`DebtData`, `Formatter`, `Ticker`,
`Announcer`, `UI`) so it can drop into a `WKWebView` inside the Kaleidoscope
app, or have its logic ported to SwiftUI.
