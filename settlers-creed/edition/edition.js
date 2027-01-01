// Shorepact itch edition shell (Claude). Systems live in session.js (Codex); see CONTRACT.md.
import { applyTheme, themes, themeAsset, defaultThemeID } from './theme/themes.js';
import {createTableAudio, tableEvent} from './audio.js';
import { createEditionCover } from './theme/cover.js';
import { openFirstLanding } from './first-landing.js';

const $ = (s) => document.querySelector(s);
const $$ = (s) => Array.from(document.querySelectorAll(s));
const prefs = {
  get(k) { try { return localStorage.getItem(k); } catch { return null; } },
  set(k, v) { try { localStorage.setItem(k, v); return true; } catch { return false; } },
};
const audio = createTableAudio();
let history = [];
try { const saved = JSON.parse(prefs.get('shorepact.itch.history')); if (Array.isArray(saved)) history = saved; } catch {}
const KEY = {
  theme: 'shorepact.itch.theme', seats: 'shorepact.itch.seats', pace: 'shorepact.itch.pace',
  board: 'shorepact.itch.boardStyle', idle: 'shorepact.itch.idleAnimations',
  name: 'shorepact.itch.profileName', reduce: 'shorepact.itch.reduceMotion', haptics: 'shorepact.itch.haptics',
};
const PACE_MS = { relaxed: 2400, tabletop: 1400, quick: 650 };
const systemMotion = window.matchMedia('(prefers-reduced-motion: reduce)');
const boardPreferences = {
  boardStyle: prefs.get(KEY.board) === 'popup3D' ? 'popup3D' : 'flat',
  idleAnimations: prefs.get(KEY.idle) !== 'false',
  reduceMotion: prefs.get(KEY.reduce) === 'true',
  haptics: prefs.get(KEY.haptics) !== 'false',
  playerName: prefs.get(KEY.name)?.trim().slice(0, 32) || 'You',
};
const canVibrate = typeof navigator.vibrate === 'function' && navigator.maxTouchPoints > 0;

const ui = { stage: 'title', api: null, session: null, loading: null, timer: 0, epoch: 0, view: null, seats: 2, pace: 'tabletop', paused: false };

function presentation() {
  return {
    boardStyle: boardPreferences.boardStyle, idleAnimations: boardPreferences.idleAnimations,
    reduceMotion: boardPreferences.reduceMotion || systemMotion.matches, playerName: boardPreferences.playerName,
  };
}

function refreshPresentation() {
  const options = presentation();
  document.documentElement.dataset.reduceMotion = String(options.reduceMotion);
  document.documentElement.dataset.idleAnimations = String(options.idleAnimations);
  document.documentElement.dataset.boardStyle = options.boardStyle;
  if (ui.stage === 'play' && ui.view) ui.api.renderTable($('#table'), ui.view, onHumanAction, options);
}
systemMotion.addEventListener('change', refreshPresentation);
refreshPresentation();

function vibrate() {
  if (canVibrate && boardPreferences.haptics) navigator.vibrate(18);
}

/* ---------- status line ---------- */
let noteTimer = 0;
function note(message) {
  $('#status').textContent = message || '';
  clearTimeout(noteTimer);
  if (message) noteTimer = setTimeout(() => { $('#status').textContent = ''; }, 6000);
}

/* ---------- theme ---------- */
function selectTheme(id, persist = false) {
  const theme = applyTheme(id);
  audio.selectTheme(theme.id);
  $('#selected-theme').textContent = theme.name;
  for (const b of $$('#theme-grid button, #swatches button')) b.setAttribute('aria-pressed', String(b.dataset.id === theme.id));
  if (persist) prefs.set(KEY.theme, theme.id);
  if (ui.stage === 'play' && ui.view) draw(ui.view);
}
for (const t of themes) {
  const button = document.createElement('button');
  const img = document.createElement('img');
  button.type = 'button';
  button.dataset.id = t.id;
  img.src = themeAsset(t.id, 'hero');
  img.alt = '';
  img.loading = 'lazy';
  button.append(img, document.createTextNode(t.name));
  button.addEventListener('click', () => selectTheme(t.id, true));
  $('#theme-grid').append(button);

}
$('#lid-art').append(createEditionCover());
selectTheme(prefs.get(KEY.theme) ?? defaultThemeID);

/* ---------- seats and pace ---------- */
function renderChairs() {
  const list = $('#chairs');
  list.replaceChildren();
  for (let seat = 0; seat < ui.seats; seat++) {
    const li = document.createElement('li');
    const dot = document.createElement('i');
    dot.style.setProperty('--c', `var(--seat-${seat})`);
    li.append(dot, document.createTextNode(seat === 0 ? boardPreferences.playerName : `Bot, seat ${seat + 1}`));
    list.append(li);
  }
}
ui.seats = [2, 3, 4].includes(Number(prefs.get(KEY.seats))) ? Number(prefs.get(KEY.seats)) : 2;
for (const input of $$('input[name=seats]')) {
  input.checked = Number(input.value) === ui.seats;
  input.addEventListener('change', () => { ui.seats = Number(input.value); prefs.set(KEY.seats, String(ui.seats)); renderChairs(); });
}
renderChairs();
const storedPace = prefs.get(KEY.pace);
if (Object.hasOwn(PACE_MS, storedPace)) ui.pace = storedPace;
else if (storedPace === 'normal' || storedPace === 'fast') {
  ui.pace = storedPace === 'fast' ? 'quick' : 'tabletop';
  prefs.set(KEY.pace, ui.pace);
}
for (const input of $$('input[name=pace]')) {
  input.checked = input.value === ui.pace;
  input.addEventListener('change', () => { ui.pace = input.value; prefs.set(KEY.pace, ui.pace); });
}

/* ---------- engine and session ---------- */
function loadEngine() {
  if (ui.loading) return ui.loading;
  $('#engine-state').textContent = 'Loading the game…';
  ui.loading = (async () => {
    const [api, sessionModule] = await Promise.all([import('./game/table.js'), import('./session.js')]);
    await api.initializeTableEngine();
    ui.api = api;
    ui.session = await sessionModule.openSession({ api });
    $('#engine-state').textContent = '';
    refreshTitle();
    return ui.session;
  })().catch((error) => {
    ui.loading = null;
    $('#engine-state').textContent = 'The game could not start in this browser (' + (error?.message || 'unknown error') + '). Reload the page, or try a current version of Chrome, Firefox, Safari or Edge.';
    throw error;
  });
  return ui.loading;
}

function relativeTime(iso) {
  const seconds = Math.round((Date.parse(iso) - Date.now()) / 1000);
  if (!Number.isFinite(seconds)) return '';
  const rtf = new Intl.RelativeTimeFormat(undefined, { numeric: 'auto' });
  const abs = Math.abs(seconds);
  if (abs < 60) return rtf.format(seconds, 'second');
  if (abs < 3600) return rtf.format(Math.round(seconds / 60), 'minute');
  if (abs < 86400) return rtf.format(Math.round(seconds / 3600), 'hour');
  return rtf.format(Math.round(seconds / 86400), 'day');
}

function refreshTitle() {
  const save = ui.session?.hasSave?.() ?? null;
  $('#continue-block').hidden = !save;
  $('#no-saves').hidden = Boolean(save);
  if (save) {
    const parts = [`${save.seats} players`];
    if (Number.isFinite(save.turns)) parts.push(save.turns > 0 ? `turn ${save.turns}` : 'placing settlements');
    const when = save.savedAt ? relativeTime(save.savedAt) : '';
    if (when) parts.push(`saved ${when}`);
    $('#continue-meta').textContent = parts.join(', ');
  }
}

/* ---------- stages ---------- */
function setStage(stage) {
  ui.stage = stage;
  $('#app').dataset.stage = stage;
  $('#title').hidden = stage !== 'title';
  $('#play').hidden = stage !== 'play';
}

function stopBots() { clearTimeout(ui.timer); ui.timer = 0; }

function goTitle() {
  ui.epoch++;
  stopBots();
  ui.view = null;
  $('#table').replaceChildren();
  setStage('title');
  refreshTitle();
  $('[data-page=setup]').focus();
}

function draw(view) {
  const event = tableEvent(ui.view, view);
  if (event) audio.cue(event);
  ui.view = view;
  ui.api.renderTable($('#table'), view, onHumanAction, presentation());
}

function enterPlay(view) {
  ui.epoch++;
  for (const dialog of $$('dialog[open]')) dialog.close();
  ui.view = null;
  setStage('play');
  draw(view);
  $('#play-heading').focus({ preventScroll: true });
  advance();
}

async function startGame(seats) {
  const button = $('#start');
  button.disabled = true;
  try {
    await loadEngine();
    enterPlay(ui.session.start({ seats }));
  } catch (error) {
    note(error?.message || 'The game could not start.');
  } finally {
    button.disabled = false;
  }
}

async function continueGame() {
  try {
    await loadEngine();
    const view = ui.session.resume();
    if (!view) {
      note('That saved game could not be opened, so it was cleared.');
      refreshTitle();
      return;
    }
    enterPlay(view);
  } catch (error) {
    note(error?.message || 'The saved game could not be opened.');
  }
}

/* ---------- turns ---------- */
function onHumanAction(action) {
  if (ui.stage !== 'play') return;
  try {
    const view = ui.session.move(action);
    vibrate();
    if (Object.hasOwn(action, 'roll')) audio.cue('dicePress');
    note('');
    draw(view);
  } catch (error) {
    audio.cue('error');
    note(error?.message || 'That move is not allowed right now.');
    return;
  }
  advance();
}

function advance() {
  stopBots();
  if (ui.stage !== 'play') return;
  if (ui.session.result()) { showResult(); return; }
  if (ui.paused || !ui.session.botPending()) return;
  const epoch = ui.epoch;
  ui.timer = setTimeout(() => {
    if (epoch !== ui.epoch || ui.stage !== 'play' || ui.paused) return;
    try {
      const step = ui.session.stepBot();
      if (step) draw(step.view);
    } catch (error) {
      note(error?.message || 'A bot could not finish its move.');
      return;
    }
    advance();
  }, PACE_MS[ui.pace]);
}

function showResult() {
  const r = ui.session.result();
  if (!r) return;
  const standings = r.standings || [];
  const winner = standings.find((s) => s.seat === r.winner);
  $('#result-title').textContent = r.humanWon ? 'You won the table' : `${winner?.name ?? 'Another seat'} won the table`;
  const list = $('#standings');
  list.replaceChildren();
  for (const s of standings) {
    const li = document.createElement('li');
    const dot = document.createElement('i');
    const name = document.createElement('span');
    const points = document.createElement('b');
    dot.style.setProperty('--c', `var(--seat-${s.seat})`);
    name.textContent = s.seat === 0 ? boardPreferences.playerName : s.name;
    points.textContent = `${s.points} ${s.points === 1 ? 'point' : 'points'}`;
    li.append(dot, name, points);
    list.append(li);
  }
  $('#result-meta').textContent = Number.isFinite(r.turns) ? `${r.turns} turns` : '';
  history = [{won:r.humanWon, turns:r.turns}, ...history].slice(0,100);
  prefs.set('shorepact.itch.history', JSON.stringify(history));
  ui.session.abandon();
  openDialog('#result');
}

/* ---------- dialogs ---------- */
function openDialog(selector, nested = false) {
  const dialog = $(selector);
  if (dialog.open) return;
  if (!nested) for (const open of $$('dialog[open]').reverse()) open.close();
  if (ui.stage === 'play') { ui.paused = true; stopBots(); }
  dialog.returnValue = '';
  dialog.showModal();
}
function anyDialogOpen() { return $$('dialog[open]').length > 0; }
function resumeAfterDialogs() {
  if (anyDialogOpen()) return;
  ui.paused = false;
  if (ui.stage === 'play') advance();
}

$('#menu').addEventListener('close', () => {
  const choice = $('#menu').returnValue;
  if (choice === 'new') openDialog('#confirm-new');
  else if (choice === 'title') goTitle();
  resumeAfterDialogs();
});
$('#confirm-new').addEventListener('close', () => {
  if ($('#confirm-new').returnValue === 'new') { startGame(ui.seats); }
  resumeAfterDialogs();
});
$('#result').addEventListener('close', () => {
  const choice = $('#result').returnValue;
  if (choice === 'again') startGame(ui.seats);
  else if (choice === 'title') goTitle();
  resumeAfterDialogs();
});
for (const id of ['#rules','#themes','#setup','#saves','#records','#settings','#board','#audio','#preferences','#help']) {
  $(id).addEventListener('close', resumeAfterDialogs);
}

for (const button of $$('[data-page]')) button.addEventListener('click', () => {
  const page = button.dataset.page;
  if (page === 'records') {
    const games = history.length;
    $('#record-summary').textContent = games ? `Last ${games} completed: ${history.filter(game=>game.won).length} won.` : 'No completed games on this browser.';
  }
  if (page === 'saves') refreshTitle();
  if (page === 'preferences') {
    $('#profile-name').value = boardPreferences.playerName;
    $('#profile-name').setCustomValidity('');
    $('#reduce-motion').checked = boardPreferences.reduceMotion;
    $('#haptics').checked = boardPreferences.haptics;
  }
  audio.cue('menu');
  openDialog('#' + page, Boolean(button.closest('dialog')));
});
for (const button of $$('[data-close]')) button.addEventListener('click', () => button.closest('dialog').close());
for (const button of $$('[data-tutorial]')) button.addEventListener('click', () => openFirstLanding(button, presentation()));
for (const input of $$('input[name=board-style]')) {
  input.checked = input.value === boardPreferences.boardStyle;
  input.addEventListener('change', () => {
    boardPreferences.boardStyle = input.value;
    prefs.set(KEY.board, input.value);
    refreshPresentation();
  });
}
$('#idle-animations').checked = boardPreferences.idleAnimations;
$('#idle-animations').addEventListener('change', event => {
  boardPreferences.idleAnimations = event.target.checked;
  prefs.set(KEY.idle, String(boardPreferences.idleAnimations));
  refreshPresentation();
});
$('#haptics-setting').hidden = !canVibrate;
$('#profile-name').addEventListener('input', event => event.target.setCustomValidity(''));
$('#player-preferences').addEventListener('submit', event => {
  event.preventDefault();
  const input = $('#profile-name');
  const name = input.value.trim();
  if (!name || name.length > 32) {
    input.setCustomValidity('Enter a player name with 1–32 characters.');
    input.reportValidity();
    return;
  }
  boardPreferences.playerName = name;
  boardPreferences.reduceMotion = $('#reduce-motion').checked;
  boardPreferences.haptics = $('#haptics').checked;
  const persisted = [
    prefs.set(KEY.name, name), prefs.set(KEY.reduce, String(boardPreferences.reduceMotion)),
    prefs.set(KEY.haptics, String(boardPreferences.haptics)),
  ].every(Boolean);
  refreshPresentation();
  renderChairs();
  vibrate();
  $('#preferences').close();
  if (!persisted) note('Preferences apply to this tab. Browser storage is unavailable.');
});
function refreshAudio() {
  $('#master-audio').checked = audio.masterEnabled;
  $('#music-volume').disabled = !audio.masterEnabled;
  $('#effects-volume').disabled = !audio.masterEnabled;
  $('#preview-effect').disabled = !audio.masterEnabled || audio.volume.effectsVolume === 0;
  $('#preview-effect').hidden = audio.interrupted;
  $('#resume-audio').hidden = !audio.interrupted;
}
$('#master-audio').addEventListener('change', event => { audio.setMaster(event.target.checked); refreshAudio(); });
$('#resume-audio').addEventListener('click', () => audio.resume());
document.addEventListener('settlers-audio-state', refreshAudio);
for (const [id,key] of [['music','musicVolume'], ['effects','effectsVolume']]) {
  const slider = $('#' + id + '-volume'), level = $('#' + id + '-level');
  slider.value = Math.round(audio.volume[key] * 100);
  function updateLevel() {
    level.textContent = slider.value + '%';
    slider.setAttribute('aria-valuetext', slider.value + ' percent');
  }
  updateLevel();
  slider.addEventListener('input', () => { audio.setVolume(key, Number(slider.value) / 100); updateLevel(); refreshAudio(); });
}
refreshAudio();
$('#preview-effect').addEventListener('click', () => audio.cue('settlement'));
$('#open-menu').addEventListener('click', () => openMenu());
$('#mark').addEventListener('click', () => { if (ui.stage === 'play') openMenu(); });
function openMenu() {
  $('#save-note').textContent = ui.session?.persistent === false
    ? 'This browser is not saving games. Reloading the page starts over.'
    : 'Your game is saved after every move.';
  openDialog('#menu');
}
document.addEventListener('keydown', (event) => {
  if (event.key === 'Escape' && ui.stage === 'play' && !anyDialogOpen()) { event.preventDefault(); openMenu(); }
});

$('#new-game').addEventListener('submit', (event) => { event.preventDefault(); if (ui.session?.hasSave()) openDialog('#confirm-new'); else startGame(ui.seats); });
$('#continue').addEventListener('click', continueGame);

loadEngine().catch(() => { /* message already shown on the title screen */ });
