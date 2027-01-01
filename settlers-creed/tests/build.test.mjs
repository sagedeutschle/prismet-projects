import assert from 'node:assert/strict';
import { createHash } from 'node:crypto';
import { mkdir, mkdtemp, readFile, readdir, rm, truncate, writeFile } from 'node:fs/promises';
import os from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { build } from '../tools/build.mjs';
import { decodePath, filesUnder, validateFolder, validateLayout } from '../tools/validate.mjs';

const fixtures = fileURLToPath(new URL('./fixtures/', import.meta.url));
const temp = await mkdtemp(path.join(os.tmpdir(), 'shorepact-build-test-'));
const webbundle = path.join(temp, 'webbundle');
const edition = path.join(temp, 'edition');
const dist = path.join(temp, 'dist');
const options = { webbundle, edition, sessionDirectory: edition, dist, version: '0.1.0' };
const sha256 = data => createHash('sha256').update(data).digest('hex');

async function put(root, name, content) {
  const dest = path.join(root, name);
  await mkdir(path.dirname(dest), { recursive: true });
  await writeFile(dest, content);
}

try {
  await put(webbundle, 'game/engine.js', 'export const ready = true;');
  await put(webbundle, 'game/table.js', 'export { ready } from "./engine.js";');
  await put(webbundle, 'game/table.css', '');
  await put(webbundle, 'game/shorepact.wasm', Buffer.from([0, 97, 115, 109]));
  await put(webbundle, 'game/licenses/LICENSE.txt', 'fixture');
  await put(webbundle, 'theme/art.png', Buffer.from([0]));
  for (const name of ['app.js','config.js','activity.js','discord-sdk.js','network/foo.js','index.html','style.css']) {
    await put(webbundle, name, 'Excluded input');
  }
  await put(edition, 'session.js', 'export const engine = "webbundle-2026-11-05";');
  await put(edition, 'index.html', '<link rel="stylesheet" href=edition.css><script type=module src="./edition.js"></script>');
  await put(edition, 'edition.js', 'import {ready} from "./game/table.js";');
  await put(edition, 'edition.css', 'body { background: url("./theme/art.png"); }');
  await put(edition, 'assets/missingcase.js', '');
  await put(edition, 'dev-session.js', 'Excluded stand-in');
  const report = await build(options);
  const dir = path.join(dist, 'shorepact-itch-0.1.0');
  assert.deepEqual(JSON.parse(await readFile(path.join(dist, 'BUILD.json'), 'utf8')), report);
  assert.equal(report.shell, 'edition');
  assert.equal(report.sourceWebBundle.length, 6);
  assert.equal(report.files.length, 11);
  assert.deepEqual(report.files.map(f => f.path), (await filesUnder(dir)).map(f => f.path));
  for (const record of report.files) assert.equal(record.sha256, sha256(await readFile(path.join(dir, record.path))));
  for (const record of report.sourceWebBundle) assert.equal(record.sha256, sha256(await readFile(path.join(webbundle, record.path))));
  assert.match(await readFile(path.join(dir, 'session.js'), 'utf8'), /sha256-[a-f0-9]{64}/);
  const archive = path.join(dist, 'shorepact-itch-0.1.0-html5.zip');
  const goodArchive = sha256(await readFile(archive));

  // A visual update must still replay saves from the same rules engine.
  const replayDist = path.join(temp, 'compatibility');
  const renderer = await readFile(path.join(webbundle, 'game/table.js'));
  const bridge = await readFile(path.join(webbundle, 'game/engine.js'));
  await put(webbundle, 'game/table.js', '// Updated map rendering');
  assert.equal((await build({...options, dist: replayDist})).engineMarker, report.engineMarker);
  await put(webbundle, 'game/engine.js', 'export const ready = false;');
  assert.notEqual((await build({...options, dist: replayDist})).engineMarker, report.engineMarker);
  await put(webbundle, 'game/table.js', renderer);
  await put(webbundle, 'game/engine.js', bridge);

  // A case-insensitive host would open this file. The ZIP must agree exactly.
  await put(edition, 'assets/case.js', await readFile(path.join(fixtures, 'failures/case.js')));
  await assert.rejects(build(options), /unresolved reference .\/MissingCase\.js/);
  await rm(path.join(edition, 'assets/case.js'));
  await put(edition, 'edition.css', await readFile(path.join(fixtures, 'failures/external.css')));
  await assert.rejects(build(options), /external or root-absolute reference/);
  assert.equal(sha256(await readFile(archive)), goodArchive);
  assert.deepEqual((await readdir(dist)).sort(), ['BUILD.json','shorepact-itch-0.1.0','shorepact-itch-0.1.0-html5.zip']);
  await assert.rejects(build({ ...options, version: '../bad' }), /semver/);

  const broken = path.join(temp, 'invalid');
  await put(broken, 'page.html', '');
  await assert.rejects(validateFolder(broken), /Missing root index/);
  await put(broken, 'index.html', '');
  for (const [filename, source, error] of [
    ['entry.js', 'export * from "./absent.js"', /unresolved/],
    ['entry.js', 'import "./absent.js"', /unresolved/],
    ['entry.js', 'import("page.html")', /relative module/],
    ['entry.js', 'await import("./absent.js")', /unresolved/],
    ['entry.js', 'await import("./" + path)', /computed import/],
    ['entry.js', 'new URL("./missing", document.baseURI)', /unresolved/],
    ['entry.js', 'new URL("./missing", import.meta.url)', /unresolved/],
    ['entry.js', 'new URL("./page.html", import.meta.url + "/other")', /cannot verify base/],
    ['entry.js', 'fetch("https://example.invalid/")', /external/],
    ['entry.js', 'fetch(prefix + path)', /computed fetch/],
    ['entry.js', 'image.src = "missing.jpg"', /unresolved/],
    ['entry.js', 'image.setAttribute("src", "wrong.jpg")', /unresolved/],
    ['entry.js', 'link.setAttribute("href", "absent")', /unresolved/],
    ['entry.js', 'fetch(new Request("https://example.invalid/"))', /external/],
    ['entry.html', '<img src="https://prismet.xyz/shorepact/support">', /external/],
    ['entry.html', '<a href="https://example.invalid/">Read more</a>', /external/],
    ['entry.html', '<img src="p&#97;ge.HTML">', /unresolved/],
    ['entry.html', '<a href="./absent">x</a>', /unresolved/],
    ['entry.html', '<script type="module">import "./absent.js"</script>', /unresolved/],
    ['entry.css', '@import "./absent.css";', /unresolved/],
    ['entry.css', 'body {background:url(absent.png)}', /unresolved/],
    ['entry.js', 'new WebSocket("wss://example.invalid")', /forbidden network/],
    ['entry.js', 'const endpoint = "ws://example.invalid"', /forbidden network/],
    ['entry.js', 'const transport = "network/client.js"', /forbidden network/],
    ['entry.js', 'const sdk = "Discord"', /forbidden network/],
    ['dev-session.js', '', /Forbidden archive path/],
    ['a'.repeat(241), '', /overlong/],
  ]) {
    await put(broken, filename, source);
    await assert.rejects(validateFolder(broken), error);
    await rm(path.join(broken, filename));
  }
  const index = {path: 'index.html', bytes: 0};
  assert.throws(() => validateLayout([index, ...Array(1000).fill({path:'x', bytes:0})]), /1,000/);
  assert.throws(() => validateLayout([index, ...Array(3).fill({path:'x', bytes:200_000_000})]), /500 MB/);
  await put(broken, 'too-large.bin', '');
  await truncate(path.join(broken, 'too-large.bin'), 200_000_001);
  await assert.rejects(validateFolder(broken), /200 MB/);
  assert.throws(() => decodePath(Buffer.from([0xff])), /utf-8|encoded data/i);
  console.log('PASS: ZIP, source hashes, exclusions, atomic failure, references, network checks, limits and encoding.');
} finally { await rm(temp, { recursive: true, force: true }); }
