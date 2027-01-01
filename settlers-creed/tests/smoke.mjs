import assert from 'node:assert/strict';
import { readFile, realpath } from 'node:fs/promises';
import { createServer } from 'node:http';
import { createRequire } from 'node:module';
import { homedir } from 'node:os';
import path from 'node:path';

const require = createRequire(import.meta.url);
const { chromium } = require(process.env.PLAYWRIGHT_CORE_PATH ??
  path.join(homedir(), 'Developer', 'HexTable', 'Crossplay', 'node_modules', 'playwright-core'));
const executablePath = process.env.CHROMIUM_EXECUTABLE_PATH ??
  path.join(homedir(), 'Library/Caches/ms-playwright/chromium_headless_shell-1217/chrome-headless-shell-mac-arm64/chrome-headless-shell');
const prefix = '/embedded/shorepact/';
const types = {
  '.html': 'text/html', '.css': 'text/css', '.js': 'text/javascript',
  '.mjs': 'text/javascript', '.json': 'application/json', '.wasm': 'application/wasm',
  '.webp': 'image/webp', '.png': 'image/png', '.svg': 'image/svg+xml',
  '.woff2': 'font/woff2', '.ico': 'image/x-icon', '.jpg': 'image/jpeg'
};

function serve(root) {
  return createServer(async (req, res) => {
    try {
      const pathname = decodeURIComponent(new URL(req.url, 'http://127.0.0.1').pathname);
      if (!pathname.startsWith(prefix)) throw new Error();
      const file = await realpath(path.resolve(root, pathname.slice(prefix.length) || 'index.html'));
      if (!file.startsWith(root + path.sep)) throw new Error();
      const bytes = await readFile(file);
      res.writeHead(200, { 'Content-Type': types[path.extname(file)] ?? 'application/octet-stream' });
      res.end(bytes);
    } catch {
      res.writeHead(404).end();
    }
  });
}

// The engine supplies a policy only for flagged bot seats. A second table with
// the same seed and actions supplies seat zero's input to the production session.
async function openTable(resuming) {
  const api = await import(new URL('./game/table.js', document.baseURI).href);
  const { openSession } = await import(new URL('./session.js', document.baseURI).href);
  await api.initializeTableEngine();
  let policyTable;
  const driverApi = {
    ...api,
    startTable(settings) {
      if (settings.botSeats.includes(0)) throw new Error('Session assigned a bot to the human seat.');
      policyTable = api.startTable({ ...settings, botSeats: [0, ...settings.botSeats] });
      return api.startTable(settings);
    },
    applyMove(state, seat, action) {
      const next = api.applyMove(state, seat, action);
      policyTable = api.applyMove(policyTable, seat, action);
      return next;
    }
  };
  const session = await openSession({ api: driverApi, key: 'smoke.session' });
  if (!session.persistent) throw new Error('Expected working localStorage in the browser.');
  const view = resuming ? session.resume() : session.start({ seats: 2, seed: 1 });
  if (!view) throw new Error('Could not open the smoke table.');
  window.playSteps = limit => {
    let steps = 0;
    while (!session.result() && steps < limit) {
      if (session.botPending()) {
        const step = session.stepBot();
        if (step?.seat !== 1) throw new Error('Session claimed the wrong bot seat.');
      } else {
        const action = api.chooseBotMove(policyTable, 0);
        if (!action) throw new Error('Table stalled at action ' + session.view().revision);
        session.move(action);
      }
      steps++;
    }
    return { steps, view: session.view(), result: session.result() };
  };
  return view;
}

async function main() {
  if (process.argv.length !== 3) throw new Error('Usage: node tests/smoke.mjs <built-folder>');
  const root = await realpath(process.argv[2]);
  await readFile(path.join(root, 'index.html'));
  const server = serve(root);
  let browser;
  try {
    await new Promise((resolve, reject) => {
      server.once('error', reject);
      server.listen(0, '127.0.0.1', resolve);
    });
    const origin = 'http://127.0.0.1:' + server.address().port;
    const errors = [], loaded = new Set();
    browser = await chromium.launch({ executablePath, headless: true });
    const context = await browser.newContext({ serviceWorkers: 'block' });
    await context.route('**/*', route => {
      const url = new URL(route.request().url());
      if (url.origin === origin && url.pathname.startsWith(prefix)) return route.continue();
      errors.push('Unexpected request ' + url.href);
      return route.abort();
    });
    const page = await context.newPage();
    page.on('pageerror', error => errors.push(error.message));
    page.on('console', message => { if (message.type() === 'error') errors.push(message.text()); });
    page.on('requestfailed', request => errors.push('Request failed ' + request.url()));
    page.on('response', response => {
      if (!response.ok()) errors.push('HTTP ' + response.status() + ' ' + response.url());
      else loaded.add(new URL(response.url()).pathname);
    });
    await page.goto(origin + prefix, { waitUntil: 'networkidle' });
    await page.evaluate(openTable, false);
    const before = await page.evaluate(() => window.playSteps(30));
    assert.equal(before.steps, 30);
    await page.reload({ waitUntil: 'networkidle' });
    assert.deepEqual(await page.evaluate(openTable, true), before.view, 'reloaded view changed');
    const after = await page.evaluate(() => window.playSteps(1970));
    assert.ok(after.result, 'Game did not finish in 2000 actions.');
    assert.equal(after.result.winner, after.view.game.winner);
    assert.ok(loaded.has(prefix + 'game/shorepact.wasm'), 'Packaged WASM did not load.');
    assert.deepEqual(errors, []);
    console.log('Browser smoke passed: ' + (before.steps + after.steps) + ' actions, winner seat ' +
      after.result.winner + ', resumed after action 30, no console or request errors.');
  } finally {
    try {
      await browser?.close();
    } finally {
      if (server.listening) await new Promise(resolve => server.close(resolve));
    }
  }
}

await main();
