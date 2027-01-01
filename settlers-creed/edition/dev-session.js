// DEVELOPMENT STAND-IN for session.js (Codex owns the real one). Never ships.
// No persistence. Bot detection asks chooseBotMove for each bot seat.
export const SESSION_VERSION = 0;

export async function openSession({ api }) {
  let state = null;
  let seats = 2;
  let turns = 0;
  const botSeats = () => Array.from({ length: seats - 1 }, (_, i) => i + 1);
  // ?autoplay lets the bot logic also play seat 0, for screenshot and result-screen tests.
  const autoplay = typeof location !== 'undefined' && new URLSearchParams(location.search).has('autoplay');
  const actingSeats = () => (autoplay ? [0, ...botSeats()] : botSeats());
  const view = () => api.projectTable(state, 0);
  const nextBot = () => {
    if (!state || view().game.winner != null) return null;
    for (const seat of actingSeats()) {
      const action = api.chooseBotMove(state, seat);
      if (action) return { seat, action };
    }
    return null;
  };
  return {
    persistent: false,
    hasSave: () => null,
    start(options) {
      seats = options.seats;
      turns = 0;
      state = api.startTable({ seats, seed: options.seed ?? 1 + (crypto.getRandomValues(new Uint32Array(1))[0] % 2147483646), botSeats: actingSeats() });
      return view();
    },
    resume: () => null,
    view,
    move(action) { state = api.applyMove(state, 0, action); return view(); },
    botPending: () => nextBot() != null,
    stepBot() {
      const next = nextBot();
      if (!next) return null;
      state = api.applyMove(state, next.seat, next.action);
      return { view: view(), seat: next.seat, action: next.action };
    },
    result() {
      if (!state) return null;
      const v = view();
      if (v.game.winner == null) return null;
      const standings = v.game.players.map((p, seat) => ({ seat, name: p.name, points: v.scores?.[seat] ?? 0 }))
        .sort((a, b) => b.points - a.points);
      return { winner: v.game.winner, humanWon: v.game.winner === 0, standings, turns: v.game.turnNumber ?? turns };
    },
    abandon() { state = null; },
  };
}
