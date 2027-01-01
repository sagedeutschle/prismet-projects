import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import { homedir } from 'node:os';
import path from 'node:path';
import test from 'node:test';
import { pathToFileURL } from 'node:url';
import { parseArgs } from 'node:util';

const { values } = parseArgs({ options: { bundle: { type: 'string' } } });
const bundle = path.resolve(values.bundle ?? process.env.SHOREPACT_WEBBUNDLE ??
  path.join(homedir(), 'Developer', 'HexTable', 'Crossplay', 'WebBundle'));
const sessionURL = values.bundle
  ? pathToFileURL(path.join(bundle, 'session.js'))
  : new URL('../edition/session.js', import.meta.url);
const { openSession, SESSION_VERSION } = await import(sessionURL);
const engine = await import(pathToFileURL(path.join(bundle, 'game', 'table.js')));
await engine.initializeTableEngine(await readFile(path.join(bundle, 'game', 'shorepact.wasm')));

const storageKey = 'test.shorepact.table';
const stepLimit = 1200;
function memoryStorage() {
  const entries = new Map();
  return {
    getItem: key => entries.get(key) ?? null,
    setItem: (key, value) => entries.set(key, String(value)),
    removeItem: key => entries.delete(key),
  };
}

// Keep sight of the real engine's opaque handle without exposing it in the session API.
// The bridge generates a policy only for flagged bot seats. A second engine handle
// follows accepted moves with seat zero flagged, so it can suggest moves for the
// actual human seat. The session always uses its original, human-flagged table.
function observeEngine({ automateHuman = false } = {}) {
  const trace = { applied: [], rejected: [] };
  // The independent engine allocates its own offer UUIDs. Correlate offers
  // when they are created, then keep each accepted response in the correct table.
  const toPolicy = new Map(), toActual = new Map();
  function translated(action, ids) {
    for (const type of ['acceptTrade','rejectTrade']) {
      const id = action?.[type]?._0;
      if (id && ids.has(id)) return {[type]:{_0:ids.get(id)}};
    }
    return action;
  }
  trace.humanMove = () => translated(engine.chooseBotMove(trace.policyState, 0), toActual);
  const api = {
    ...engine,
    startTable(options) {
      const botSeats = Array.from({ length: options.seats - 1 }, (_, i) => i + 1);
      assert.deepEqual(options.botSeats, botSeats);
      trace.state = engine.startTable(options);
      if (automateHuman) trace.policyState = engine.startTable({ ...options, botSeats: [0, ...botSeats] });
      return trace.state;
    },
    applyMove(state, seat, action) {
      try {
        trace.state = engine.applyMove(state, seat, action);
      } catch (error) {
        trace.rejected.push(error);
        throw error;
      }
      if (automateHuman) {
        trace.policyState = engine.applyMove(trace.policyState, seat, translated(action, toPolicy));
        if (action.offerTrade) {
          const actual = engine.projectTable(trace.state,seat).game.activeTradeOffers.at(-1).id;
          const policy = engine.projectTable(trace.policyState,seat).game.activeTradeOffers.at(-1).id;
          toPolicy.set(actual,policy); toActual.set(policy,actual);
        }
      }
      trace.applied.push({ seat, action });
      return trace.state;
    },
  };
  return { api, trace };
}

function verifyStandings(result, view, state) {
  assert.equal(result.winner, view.game.winner);
  assert.equal(result.humanWon, view.game.winner === 0);
  assert.equal(result.turns, view.game.turnNumber);
  const seats = view.game.players.map((player, seat) => {
    // Other seats' development cards are hidden, even in the seat-zero projection.
    const hand = engine.projectTable(state, seat).game.players[seat];
    const charters = [...hand.devCards, ...hand.newDevCards].filter(c => c === 'victoryPoint');
    return { seat, name: player.name, points: view.scores[seat] + charters.length };
  });
  assert.deepEqual([...result.standings].sort((a, b) => a.seat - b.seat), seats);
  assert.ok(result.standings.every((row, i, all) => !i || row.points <= all[i - 1].points));
}

async function playGame(seats, seed, storage, persistent) {
  const { api, trace } = observeEngine({ automateHuman: true });
  const session = await openSession({ api, storage, key: storageKey });
  let view = session.start({ seats, seed });
  assert.equal(session.persistent, persistent);
  const bots = Array.from({ length: seats - 1 }, (_, i) => i + 1);
  assert.deepEqual(view.game.players.map(p => p.isBot), [false, ...bots.map(() => true)]);
  const humanDecisions = new Set();
  let steps = 0;

  while (view.game.winner == null && steps < stepLimit) {
    assert.equal(session.result(), null);
    const before = trace.applied.length;
    // Ask the real engine independently of the session's bot scheduler.
    const eligible = bots.filter(seat => engine.chooseBotMove(trace.state, seat) !== null);
    assert.equal(session.botPending(), eligible.length > 0);
    assert.equal(trace.applied.length, before);
    if (eligible.length) {
      const step = session.stepBot();
      assert.ok(step && eligible.includes(step.seat), 'stepBot must act for an eligible opponent');
      assert.equal(trace.applied.at(-1).seat, step.seat);
      assert.deepEqual(trace.applied.at(-1).action, step.action);
      view = step.view;
    } else {
      const action = trace.humanMove();
      assert.ok(action, `stalled (seats=${seats} seed=${seed} step=${steps} phase=${view.game.phase})`);
      assert.equal(session.stepBot(), null);
      assert.equal(trace.applied.length, before, 'stepBot must leave a human decision untouched');
      humanDecisions.add(view.game.phase);
      view = session.move(action);
      assert.equal(trace.applied.at(-1).seat, 0);
    }
    assert.equal(trace.applied.length, before + 1, 'exactly one engine move per step');
    steps++;
  }
  assert.ok(view.game.winner != null, `no winner in ${steps} actions (seats=${seats} seed=${seed})`);
  assert.ok(humanDecisions.has('setupSettlement') && humanDecisions.has('roll'));
  assert.equal(session.botPending(), false);
  assert.equal(session.stepBot(), null);
  const result = session.result();
  verifyStandings(result, view, trace.state);
  if (persistent) {
    const fresh = observeEngine();
    const reloaded = await openSession({ api: fresh.api, storage, key: storageKey });
    assert.deepEqual(reloaded.resume(), view, 'a fresh session must restore the complete final view');
    assert.deepEqual(reloaded.result(), result);
  }
  assert.equal(session.persistent, persistent);
  return `seats=${seats} seed=${seed} steps=${steps} turns=${view.game.turnNumber} winner=${view.game.winner}`;
}

for (const seats of [2, 3, 4]) {
  for (const seed of [1, 42, 2026]) {
    test(`real WASM completes a ${seats}-seat game with seed ${seed}`, async t => {
      t.diagnostic(await playGame(seats, seed, memoryStorage(), true));
    });
  }
}

test('throwing storage allows a complete game', async t => {
  let attempted = 0;
  function deny() { attempted++; throw new Error('Storage access denied'); }
  t.diagnostic(await playGame(2, 1, { getItem: deny, setItem: deny, removeItem: deny }, false));
  assert.ok(attempted > 0);
});

test('seat zero makes its own moves and engine errors reach the shell unchanged', async () => {
  const { api, trace } = observeEngine();
  const storage = memoryStorage();
  const session = await openSession({ api, storage, key: storageKey });
  assert.equal(session.hasSave(), null);
  assert.equal(session.resume(), null);
  const view = session.start({ seats: 4, seed: 1 });
  assert.deepEqual(view.game.players.map(p => p.isBot), [false, true, true, true]);
  assert.equal(session.botPending(), false);
  assert.equal(session.stepBot(), null);
  const original = storage.getItem(storageKey);
  assert.throws(() => session.move({ endTurn: {} }), error =>
    error === trace.rejected.at(-1) && /unavailable/i.test(error.message));
  assert.equal(trace.applied.length, 0);
  assert.equal(storage.getItem(storageKey), original);
  assert.deepEqual(session.view(), view);
  session.abandon();
  assert.equal(storage.getItem(storageKey), null);
  assert.equal(session.hasSave(), null);
});

test('fresh sessions restore an outstanding off-turn trade, its response, and the next turn', async () => {
  const storage = memoryStorage();
  async function fresh() {
    const { api } = observeEngine();
    return openSession({ api, storage, key: storageKey });
  }
  let session = await fresh();
  let view = session.start({ seats: 4, seed: 1 });
  for (let steps = 0; steps < 40 && !view.legal.canEndTurn; steps++) {
    if (session.botPending()) {
      view = session.stepBot().view;
    } else if (view.legal.settlements.length) {
      view = session.move({ placeSettlement: { _0: view.legal.settlements[0] } });
    } else if (view.legal.roads.length) {
      view = session.move({ placeRoad: { _0: view.legal.roads[0] } });
    } else {
      assert.ok(view.legal.canRoll);
      view = session.move({ roll: {} });
    }
  }
  assert.ok(view.legal.canEndTurn);
  const resources = view.game.players[0].resources;
  const give = resources.find((_, i) => i % 2 === 0 && resources[i + 1] > 0);
  assert.ok(give);
  view = session.move({
    offerTrade: { target: 3, give: [give, 1], receive: [give === 'ore' ? 'wool' : 'ore', 1] },
  });
  assert.equal(view.game.currentPlayer, 0);
  assert.equal(view.game.activeTradeOffers.length, 1);

  async function reload(expected) {
    session = await fresh();
    const saved = session.hasSave();
    assert.ok(saved.savedAt);
    assert.equal(saved.seats, 4);
    assert.equal(saved.turns, expected.game.turnNumber);
    assert.deepEqual(session.resume(), expected);
    assert.deepEqual(session.view(), expected);
  }
  await reload(view);
  assert.equal(session.botPending(), true);
  const step = session.stepBot();
  assert.equal(step.seat, 3);
  assert.equal(step.view.game.activeTradeOffers.length, 0);
  assert.equal(step.view.game.currentPlayer, 0);
  await reload(step.view);
  assert.equal(session.botPending(), false);
  assert.equal(session.stepBot(), null);
  view = session.move({ endTurn: {} });
  await reload(view);
  assert.equal(session.botPending(), true);
});

test('malformed, incompatible, and engine-rejected saves are removed', async t => {
  const storage = memoryStorage();
  const session = await openSession({ api: engine, storage, key: storageKey });
  const view = session.start({ seats: 2, seed: 42 });
  session.move({ placeSettlement: { _0: view.legal.settlements[0] } });
  const raw = storage.getItem(storageKey);
  const invalid = [
    ['corrupt JSON', () => '{'],
    ['wrong session version', save => JSON.stringify({ ...save, version: SESSION_VERSION + 1 })],
    ['wrong engine marker', save => JSON.stringify({ ...save, engine: 'incompatible' })],
    ['engine rejects a move', save => {
      save.moves[0].action = { endTurn: {} }; // Valid action encoding, illegal during setup.
      return JSON.stringify(save);
    }],
  ];
  for (const [label, corrupt] of invalid) {
    await t.test(label, async () => {
      const { api, trace } = observeEngine();
      storage.setItem(storageKey, corrupt(JSON.parse(raw)));
      const restored = await openSession({ api, storage, key: storageKey });
      assert.equal(restored.resume(), null);
      assert.equal(storage.getItem(storageKey), null);
      assert.equal(restored.hasSave(), null);
      if (label === 'engine rejects a move') assert.equal(trace.rejected.length, 1);
    });
  }
});
