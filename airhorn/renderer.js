// Airhorn — plays a real air-horn recording.
// Sound: "Air Horn" by Mike Koenig, CC BY 3.0 (via SoundBible). See README.

const SRC = 'airhorn.mp3';

const button = document.getElementById('horn');

// Warm the browser cache so the very first blast fires instantly.
new Audio(SRC).load();

let voices = 0; // blasts currently playing -> drives the "active" visual

function setActive(on) {
  document.body.classList.toggle('active', on);
}

function blast() {
  const a = new Audio(SRC); // fresh instance => presses can overlap (airhorn spam)
  a.volume = 1.0;
  voices++;
  setActive(true);

  const done = () => {
    voices = Math.max(0, voices - 1);
    if (voices === 0) setActive(false);
  };
  a.addEventListener('ended', done, { once: true });
  a.addEventListener('error', done, { once: true });

  a.play().catch(done); // allowed: we're inside a user gesture
}

// ---- Wiring -------------------------------------------------------------

button.addEventListener('pointerdown', (e) => {
  e.preventDefault();
  blast();
});

// Spacebar fires a blast too (ignore auto-repeat from a held key).
window.addEventListener('keydown', (e) => {
  if (e.code === 'Space' && !e.repeat) {
    e.preventDefault();
    blast();
  }
});

// No context menu on right-click of the button.
button.addEventListener('contextmenu', (e) => e.preventDefault());
