export const SESSION_VERSION = 1;
const ENGINE_VERSION = 'webbundle-2026-11-05';
const LEGACY_ENGINE = 'sha256-b4a73965e21d282628bb4826e39716b09901ba96edff10507ae542bf21722b63';
const MAX_SEED = 2147483647;

function isSeatCount(seats) {
  return Number.isInteger(seats) && seats >= 2 && seats <= 4;
}

function newTable(api, seats, seed, legacyNames = false) {
  const botSeats = Array.from({ length: seats - 1 }, (_, i) => i + 1);
  return {
    state: api.startTable({ seats, seed, botSeats, legacyNames }),
    botSeats,
    // A replay generates new UUIDs. Keep the original offer IDs visible to the
    // shell and translate responses back to the engine's current IDs.
    savedIds: new Map(),
    liveIds: new Map()
  };
}

function tradeResponse(action, ids) {
  for (const type of ['acceptTrade', 'rejectTrade']) {
    const id = action?.[type]?._0;
    const translated = typeof id === 'string' && ids.get(id.toUpperCase());
    if (translated) return { ...action, [type]: { ...action[type], _0: translated } };
  }
  return action;
}

function resourcePairs(values) {
  // Swift encodes these dictionaries as alternating keys and values in hash
  // order, which can change even between two projections of the same handle.
  const pairs = [];
  for (let i = 0; i < values.length; i += 2) pairs.push([values[i], values[i + 1]]);
  pairs.sort(([a], [b]) => a.localeCompare(b));
  return pairs.flat();
}

function humanView(api, table) {
  const view = api.projectTable(table.state, 0);
  for (const player of view.game.players) player.resources = resourcePairs(player.resources);
  for (const offer of view.game.activeTradeOffers) {
    offer.id = table.savedIds.get(offer.id.toUpperCase()) ?? offer.id;
    offer.give = resourcePairs(offer.give);
    offer.receive = resourcePairs(offer.receive);
  }
  return view;
}

// A WebBundle handle contains only a revision. The private Swift save (including
// its UInt64 RNG state) stays in the engine's WeakMap. Rebuild it from the seed
// and accepted actions; never re-run bot strategy while loading a save.
function applyRecorded(api, table, entry, replay) {
  const { seat, action } = entry;
  const next = api.applyMove(table.state, seat, tradeResponse(action, table.liveIds));
  if (action.offerTrade) {
    const offers = api.projectTable(next, seat).game.activeTradeOffers;
    const id = offers.at(-1).id;
    if (replay) {
      const savedId = entry.offerId;
      if (typeof savedId !== 'string' ||
          !/^[0-9A-F]{8}(-[0-9A-F]{4}){3}-[0-9A-F]{12}$/i.test(savedId) ||
          table.liveIds.has(savedId.toUpperCase())) {
        throw new Error('Invalid saved trade offer.');
      }
      table.liveIds.set(savedId.toUpperCase(), id);
      table.savedIds.set(id.toUpperCase(), savedId);
    } else {
      entry.offerId = id;
    }
  }
  table.state = next;
}

export async function openSession({ api, storage, key = 'shorepact.itch.table' }) {
  let persistent = false;
  let table, save, currentView;
  // undefined means the bot has not been consulted for this revision yet.
  let pending;

  try {
    if (storage === undefined) storage = globalThis.localStorage;
    if (storage) {
      storage.getItem(key);
      persistent = true;
    }
  } catch {
    // Browser privacy settings can throw even on access to localStorage.
  }

  function removeSave() {
    if (!persistent) return;
    try {
      storage.removeItem(key);
    } catch {
      persistent = false;
    }
  }

  function readSave() {
    if (!persistent) return null;
    let raw;
    try {
      raw = storage.getItem(key);
    } catch {
      persistent = false;
      return null;
    }
    if (raw === null) return null;
    try {
      const value = JSON.parse(raw);
      if (value.version === SESSION_VERSION && [ENGINE_VERSION, LEGACY_ENGINE].includes(value.engine) &&
          isSeatCount(value.seats) && Number.isInteger(value.seed) &&
          value.seed > 0 && value.seed <= MAX_SEED && Array.isArray(value.moves) &&
          Number.isInteger(value.turns) && value.turns >= 0 &&
          typeof value.savedAt === 'string' && Number.isFinite(Date.parse(value.savedAt))) return value;
    } catch {
      // A malformed record has no resumable game.
    }
    removeSave();
    return null;
  }

  function record() {
    save.savedAt = new Date().toISOString();
    save.turns = currentView.game.turnNumber;
    if (persistent) {
      try {
        storage.setItem(key, JSON.stringify(save));
      } catch {
        // A failed update must not advertise an older game as the current save.
        removeSave();
        persistent = false;
      }
    }
  }

  function reset() {
    table = save = currentView = pending = undefined;
  }

  function play(seat, action) {
    if (!table) throw new Error('Start or resume a table first.');
    const entry = { seat, action };
    applyRecorded(api, table, entry, false);
    // The shell may reuse or mutate its action object after move() returns.
    save.moves.push(structuredClone(entry));
    pending = undefined;
    currentView = humanView(api, table);
    record();
    return currentView;
  }

  function nextBot() {
    if (!table || currentView.game.winner != null) return null;
    if (pending !== undefined) return pending;
    const { currentPlayer, activeTradeOffers } = currentView.game;
    if (!activeTradeOffers.some(offer => offer.target === 0)) {
      // Allow an off-turn response before its owner can end the turn.
      const seats = table.botSeats.filter(seat => seat !== currentPlayer);
      if (table.botSeats.includes(currentPlayer)) seats.push(currentPlayer);
      for (const seat of seats) {
        const action = api.chooseBotMove(table.state, seat);
        if (action != null) {
          pending = { seat, action: tradeResponse(action, table.savedIds) };
          return pending;
        }
      }
    }
    pending = null;
    return null;
  }

  return {
    get persistent() { return persistent; },
    hasSave() {
      const value = readSave();
      return value && { seats: value.seats, savedAt: value.savedAt, turns: value.turns };
    },
    start({ seats, seed = 1 + Math.floor(Math.random() * MAX_SEED) }) {
      if (!isSeatCount(seats)) throw new RangeError('Choose 2–4 seats.');
      const fresh = newTable(api, seats, seed);
      currentView = humanView(api, fresh);
      table = fresh;
      save = { version: SESSION_VERSION, engine: ENGINE_VERSION, seats, seed, moves: [] };
      pending = undefined;
      record();
      return currentView;
    },
    resume() {
      const value = readSave();
      reset();
      if (!value) return null;
      try {
        const fresh = newTable(api, value.seats, value.seed, value.engine === LEGACY_ENGINE);
        for (const entry of value.moves) applyRecorded(api, fresh, entry, true);
        const view = humanView(api, fresh);
        if (view.game.turnNumber !== value.turns) throw new Error('Invalid saved turn.');
        table = fresh;
        save = value;
        currentView = view;
        return view;
      } catch {
        removeSave();
        return null;
      }
    },
    view() { return currentView ?? null; },
    move(action) { return play(0, action); },
    botPending() { return nextBot() !== null; },
    stepBot() {
      const bot = nextBot();
      if (!bot) return null;
      return { ...bot, view: play(bot.seat, bot.action) };
    },
    result() {
      const winner = currentView?.game.winner;
      if (winner == null) return null;
      const standings = currentView.game.players.map(({ index: seat, name }) => {
        // The public scoreboard omits victory-point cards, even at game over.
        const view = seat === 0 ? currentView : api.projectTable(table.state, seat);
        const hand = view.game.players[seat];
        const charters = [...hand.devCards, ...hand.newDevCards].filter(card => card === 'victoryPoint');
        return { seat, name, points: view.scores[seat] + charters.length };
      });
      standings.sort((a, b) => b.points - a.points || a.seat - b.seat);
      return { winner, humanWon: winner === 0, standings, turns: currentView.game.turnNumber };
    },
    abandon() {
      removeSave();
      reset();
    }
  };
}
