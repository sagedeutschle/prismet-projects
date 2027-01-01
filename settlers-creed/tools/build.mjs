import { createHash } from 'node:crypto';
import { execFileSync } from 'node:child_process';
import { lstat, mkdir, mkdtemp, readFile, readdir, rename, rm, writeFile } from 'node:fs/promises';
import path from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';
import { parseArgs } from 'node:util';
import { filesUnder, validateFolder, validateLayout } from './validate.mjs';

const here = path.dirname(fileURLToPath(import.meta.url));
const repo = path.dirname(here);
const fixture = path.join(repo, 'tests/fixtures/shell');
const core = ['game/engine.js', 'game/table.js', 'game/table.css', 'game/shorepact.wasm'];
const shell = ['index.html', 'edition.js', 'edition.css'];
const sourceMarker = 'webbundle-2026-11-05';
const semver = /^(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)(?:-((?:0|[1-9]\d*|[\da-zA-Z-]*[a-zA-Z-][\da-zA-Z-]*)(?:\.(?:0|[1-9]\d*|[\da-zA-Z-]*[a-zA-Z-][\da-zA-Z-]*))*))?(?:\+[\da-zA-Z-]+(?:\.[\da-zA-Z-]+)*)?$/;
const sha256 = data => createHash('sha256').update(data).digest('hex');
// Older releases included the board renderer in the replay identity. Preserve their
// on-disk IDs for the exact shipped rules engine and bridge, across visual updates.
const shippedReplayIds = new Map([
  ['88205afca7c042799d8dac3553ed05bb53c9a1c7bbbd9ff55ee345c3241c424e', 'sha256-b4bde20c3866d2f512edcfa65a91f3c009c9718c3f6c63ed61bef5ed558e0422'],
  ['2ac51f4c4b1a2ca2cd0d8e522930d21e287fbd8605ad97a04cdc8e968a892b0a', 'sha256-b4a73965e21d282628bb4826e39716b09901ba96edff10507ae542bf21722b63']
]);

async function statIfPresent(file) {
  try { return await lstat(file); }
  catch (error) { if (error.code !== 'ENOENT') throw error; return null; }
}

// Check the source spelling too. macOS can open a differently cased file.
async function exactEntry(directory, name) {
  if (!(await readdir(directory)).includes(name)) throw new Error('Missing input ' + path.join(directory, name));
  return lstat(path.join(directory, name));
}

async function stageInputs(webbundle, edition, sessionDirectory, stage) {
  const inputs = [];
  async function addFile(directory, name, subdir, source) {
    const stat = await exactEntry(directory, name);
    if (!stat.isFile()) throw new Error('Expected regular input file: ' + name);
    inputs.push({ path: subdir + name, bytes: stat.size, from: path.join(directory, name), source });
  }
  async function addTree(directory, name, prefix, source) {
    if (!(await exactEntry(directory, name)).isDirectory()) throw new Error('Expected directory: ' + name);
    const base = path.join(directory, name);
    for (const file of await filesUnder(base, prefix + name + '/')) {
      inputs.push({ ...file, from: path.join(directory, file.path.slice(prefix.length)), source });
    }
  }

  if (!(await exactEntry(webbundle, 'game')).isDirectory()) throw new Error('Missing WebBundle game directory');
  const game = path.join(webbundle, 'game');
  for (const name of core) await addFile(game, path.basename(name), 'game/', true);
  if (await statIfPresent(path.join(game, 'popup-board.js'))) {
    await addFile(game, 'popup-board.js', 'game/', true);
  }
  await addTree(game, 'licenses', 'game/', true);
  await addTree(webbundle, 'theme', '', true);
  if (await statIfPresent(path.join(webbundle, 'icons'))) await addTree(webbundle, 'icons', '', true);

  const contents = await readdir(edition);
  const useFixture = shell.every(name => !contents.includes(name));
  if (useFixture) {
    console.warn('Claude shell missing; building tests/fixtures/shell for systems validation.');
    await addFile(fixture, 'index.html', '', false);
  } else {
    for (const name of shell) await addFile(edition, name, '', false);
    if (contents.includes('first-landing.js')) {
      await addFile(edition, 'first-landing.js', '', false);
      await addFile(edition, 'first-landing.css', '', false);
    }
    if ((await readFile(path.join(edition, 'edition.js'), 'utf8')).includes("from './audio.js'")) {
      await addFile(webbundle, 'audio.js', '', true);
      await addTree(webbundle, 'audio', '', true);
    }
    if (contents.includes('assets')) await addTree(edition, 'assets', '', false);
  }
  await addFile(sessionDirectory, 'session.js', '', false);
  validateLayout(inputs);

  const sourceWebBundle = [];
  // Stage the exact bytes we hashed, including files another worktree may update.
  let engineMarker;
  for (const file of inputs) {
    let data = await readFile(file.from);
    if (file.source) sourceWebBundle.push({ path: file.path, bytes: data.length, sha256: sha256(data) });
    if (file.path === 'session.js') {
      const engineFiles = ['game/engine.js', 'game/shorepact.wasm'];
      const hashes = engineFiles.map(name => sourceWebBundle.find(entry => entry.path === name).sha256);
      const rulesHash = sha256(hashes.join('\n'));
      engineMarker = shippedReplayIds.get(rulesHash) ?? 'sha256-' + rulesHash;
      const source = data.toString('utf8');
      if (source.split(sourceMarker).length !== 2) throw new Error('Expected one engine marker in session.js');
      data = Buffer.from(source.replace(sourceMarker, engineMarker));
    }
    const destination = path.join(stage, file.path);
    await mkdir(path.dirname(destination), { recursive: true });
    await writeFile(destination, data);
  }
  return { shell: useFixture ? 'tests/fixtures/shell' : 'edition', engineMarker, sourceWebBundle };
}

async function installArtifacts(stage, dist, names) {
  const lock = path.join(dist, '.install-lock');
  await mkdir(lock);
  const saved = [];
  const installed = [];
  try {
    for (const name of names) {
      const dest = path.join(dist, name);
      if (await statIfPresent(dest)) {
        await rename(dest, path.join(stage, 'previous-' + name));
        saved.push(name);
      }
      await rename(path.join(stage, name), dest);
      installed.push(name);
    }
  } catch (error) {
    for (const name of installed.reverse()) await rename(path.join(dist, name), path.join(stage, name));
    for (const name of saved) await rename(path.join(stage, 'previous-' + name), path.join(dist, name));
    throw error;
  } finally { await rm(lock, { recursive: true }); }
}

export async function build({ webbundle, version, edition = path.join(repo, 'edition'), sessionDirectory = path.join(repo, 'edition'), dist = path.join(repo, 'dist') }) {
  if (!webbundle || !semver.test(version ?? '')) throw new Error('Usage: node tools/build.mjs --webbundle <path> --version <semver>');
  const folder = 'shorepact-itch-' + version;
  const archive = folder + '-html5.zip';
  await mkdir(dist, { recursive: true });
  const stage = await mkdtemp(path.join(dist, '.stage-'));
  try {
    const directory = path.join(stage, folder);
    await mkdir(directory);
    const metadata = await stageInputs(webbundle, edition, sessionDirectory, directory);
    const files = await validateFolder(directory);
    for (const file of files) file.sha256 = sha256(await readFile(path.join(directory, file.path)));
    const manifest = { version, ...metadata, files };
    await writeFile(path.join(stage, 'BUILD.json'), JSON.stringify(manifest, null, 2) + '\n');
    execFileSync('python3', [path.join(here, 'archive.py'), directory, path.join(stage, archive), path.join(stage, 'BUILD.json')], { stdio: 'inherit' });
    await installArtifacts(stage, dist, [folder, archive, 'BUILD.json']);
    console.log('Validated ' + files.length + ' files in ' + path.join(dist, archive) + ' (shell: ' + metadata.shell + ')');
    return manifest;
  } finally { await rm(stage, { recursive: true, force: true }); }
}

if (process.argv[1] && import.meta.url === pathToFileURL(path.resolve(process.argv[1])).href) {
  try {
    const { values } = parseArgs({ options: { webbundle: {type:'string'}, edition: {type:'string'}, version: {type:'string'} } });
    await build(values);
  } catch (error) {
    console.error(error.message);
    process.exitCode = 1;
  }
}
