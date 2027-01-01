import path from 'node:path';
import { lstat, readdir, readFile } from 'node:fs/promises';

const utf8 = new TextDecoder('utf-8', { fatal: true });

export function decodePath(raw) {
  return utf8.decode(raw);
}

export async function filesUnder(directory, prefix = '') {
  const files = [];
  for (const raw of await readdir(directory, { encoding: 'buffer' })) {
    const name = decodePath(raw);
    const relative = prefix + name;
    const absolute = path.join(directory, name);
    if (Array.from(relative).length > 240 || /[\\\x00-\x1f\x7f]/.test(relative)) {
      throw new Error('Invalid or overlong archive path: ' + relative);
    }
    const stat = await lstat(absolute);
    if (stat.isDirectory()) files.push(...await filesUnder(absolute, relative + '/'));
    else if (stat.isFile()) files.push({ path: relative, bytes: stat.size });
    else throw new Error('Expected regular file or directory: ' + relative);
  }
  return files.sort((a, b) => a.path < b.path ? -1 : Number(a.path > b.path));
}

export function validateLayout(files) {
  if (!files.some(file => file.path === 'index.html')) throw new Error('Missing root index.html');
  if (files.length > 1000) throw new Error('Archive exceeds 1,000 files');
  let total = 0;
  for (const file of files) {
    if (file.bytes > 200_000_000) throw new Error('File exceeds 200 MB: ' + file.path);
    if (/(?:^|\/)(?:dev-session\.js|discord[^/]*|network)(?:\/|$)/i.test(file.path)) {
      throw new Error('Forbidden archive path: ' + file.path);
    }
    total += file.bytes;
  }
  if (total > 500_000_000) throw new Error('Archive exceeds 500 MB');
}

function referenceValidator(file, names) {
  return (raw, base = file) => {
    const value = raw.trim();
    if (!value || /^[?#]/.test(value) || value.startsWith('data:')) return;
    if (/^(?:[a-z][\w.+-]*:|\/|\\)/i.test(value)) {
      throw new Error(file + ': external or root-absolute reference ' + value);
    }
    const target = decodeURIComponent(value.split(/[?#]/, 1)[0]);
    const resolved = path.posix.join(path.posix.dirname(base), target);
    if (!names.has(resolved)) throw new Error(file + ': unresolved reference ' + value + ' (expected ' + resolved + ')');
  };
}

function checkCSS(source, check, base) {
  const css = source.replace(/\/\*[\s\S]*?\*\//g, '');
  for (const match of css.matchAll(/\burl\(\s*(?:"([^"]*)"|'([^']*)'|([^\s)]+))\s*\)|@import\s+["']([^"']+)["']/gi)) {
    check(match[1] ?? match[2] ?? match[3] ?? match[4], base);
  }
}

// Only the generated artwork catalogue constructs a URL at runtime. Its two
// finite input sets let us check every possible output without running JS.
function checkThemeCatalog(source, check) {
  const expression = /new\s+URL\(\s*"\.\/art\/"\s*\+\s*knownTheme\(id\)\.id\s*\+\s*"\/"\s*\+\s*slot\s*\+\s*"\.webp"\s*,\s*import\.meta\.url\s*\)/;
  if (!expression.test(source)) return source;
  const themes = JSON.parse(/export const themes = (\[[\s\S]*?\]);/.exec(source)?.[1]);
  const slots = JSON.parse(/const slots = new Set\((\[[\s\S]*?\])\);/.exec(source)?.[1]);
  for (const { id } of themes) {
    for (const slot of slots) check('./art/' + id + '/' + slot + '.webp');
  }
  return source.replace(expression, 'null');
}

const tokenPattern = /\/\*[\s\S]*?\*\/|\/\/[^\r\n]*|"(?:\\[\s\S]|[^"\\])*"|'(?:\\[\s\S]|[^'\\])*'|\x60(?:\\[\s\S]|[^\x60\\])*\x60|[a-zA-Z_$][\w$]*|[^\s]/g;

function jsString(token) {
  if (!token || !/^["'\x60]/.test(token)) return null;
  if (token.startsWith('\x60') && token.includes('\x24{')) return null;
  return token.slice(1, -1).replace(/\\(?:u\{([\da-f]+)\}|u([\da-f]{4})|x([\da-f]{2})|([\s\S]))/gi,
    (_, cp, u, x, escaped) => cp || u || x ? String.fromCodePoint(parseInt(cp || u || x, 16)) : escaped);
}

function checkJS(source, file, check, inline = false) {
  if (file === 'audio.js' && source.includes("fetch('./audio/' + name)")) {
    // Enumerate the generated asset paths before checking the module's fixed references.
    const variants = new Set(['menu','confirm','dicePress','settlement','road','city']);
    const cues = [...variants,'cancel','connectionLost','diceResult','error','raider','resources','tradeAccept','tradeOffer','tradeReject','turn','win'];
    for (const theme of ['blockprint','chalkboard','clockwork','cottagecore','cyberpunk','frostbound','imperial','inkmap','paintedwood','stainedglass','pixelquest']) {
      check('./audio/sh-music-' + theme + '.m4a');
      for (const cue of cues) for (let i=0; i<(variants.has(cue) ? 3 : 1); i++) check('./audio/sh-sfx-' + theme + '-' + cue + '-' + i + '.wav');
    }
    source = source.replace("fetch('./audio/' + name)", "Promise.resolve()");
  }
  if (file === 'theme/themes.js') source = checkThemeCatalog(source, check);
  const tokens = Array.from(source.matchAll(tokenPattern), m => m[0]).filter(t => !t.startsWith('//') && !t.startsWith('/*'));
  const page = inline ? file : 'index.html';
  function literal(index, kind) {
    const value = jsString(tokens[index]);
    if (value === null) throw new Error(file + ': cannot verify computed ' + kind);
    return value;
  }
  function moduleReference(value) {
    if (!value.startsWith('./') && !value.startsWith('../')) throw new Error(file + ': expected relative module specifier: ' + value);
    check(value);
  }
  for (let i = 0; i < tokens.length; i++) {
    const t = tokens[i];
    if (t === 'import' && tokens[i + 1] === '(') {
      if (![',', ')'].includes(tokens[i + 3])) throw new Error(file + ': cannot verify computed import()');
      moduleReference(literal(i + 2, 'import()'));
    } else if ((t === 'from' || t === 'import') && jsString(tokens[i + 1]) !== null) {
      moduleReference(jsString(tokens[i + 1]));
    } else if (t === 'new' && tokens[i + 1] === 'URL' && tokens[i + 2] === '(') {
      const value = literal(i + 3, 'new URL()');
      const documentBase = tokens.slice(i + 5, i + 9).join('') === 'document.baseURI)';
      const moduleBase = tokens.slice(i + 5, i + 11).join('') === 'import.meta.url)';
      if (tokens[i + 4] !== ',' || !(moduleBase || documentBase)) {
        throw new Error(file + ': cannot verify base or computed path in new URL()');
      }
      check(value, moduleBase ? file : page);
    } else if ((t === 'Request' && tokens[i - 1] === 'new' || t === 'fetch') && tokens[i + 1] === '(') {
      if (tokens[i + 2] === 'new' && ['URL', 'Request'].includes(tokens[i + 3])) continue;
      if (![',', ')'].includes(tokens[i + 3])) throw new Error(file + ': cannot verify computed fetch()');
      check(literal(i + 2, 'fetch()'), page);
    } else if (t === 'setAttribute' && tokens[i + 1] === '(' && ['src', 'href', 'xlink:href'].includes(jsString(tokens[i + 2])?.toLowerCase())) {
      if (tokens[i + 3] === ',' && jsString(tokens[i + 4]) !== null) {
        if (tokens[i + 5] !== ')') throw new Error(file + ': cannot verify computed attribute');
        check(jsString(tokens[i + 4]), page);
      }
    } else if (['src', 'href'].includes(jsString(t) ?? t) && ['=', ':'].includes(tokens[i + 1]) && jsString(tokens[i + 2]) !== null) {
      if (tokens[i + 3] === '+') throw new Error(file + ': cannot verify computed ' + t);
      check(jsString(tokens[i + 2]), page);
    }
  }
}

function htmlEntities(value) {
  return value.replace(/&(?:#(\d+)|#x([\da-f]+)|(amp|quot|apos|lt|gt));/gi,
    (_, d, x, name) => name ? ({amp:'&', quot:'"', apos:"'", lt:'<', gt:'>'})[name.toLowerCase()]
      : String.fromCodePoint(parseInt(d || x, d ? 10 : 16)));
}

function checkMarkup(source, file, check) {
  const supportLinks = new Set(['https://prismet.xyz/shorepact/privacy', 'https://prismet.xyz/shorepact/support']);
  const tags = source.replace(/<!--[\s\S]*?-->/g, '').replace(/(<(script|style)\b[^>]*>)([\s\S]*?)<\/\2\s*>/gi,
    (_, tag, type, body) => {
      if (type.toLowerCase() === 'script') checkJS(body, file, check, true);
      else checkCSS(body, check, file);
      return tag;
    });
  for (const tag of tags.matchAll(/<[a-zA-Z][\w:-]*(?:[^>"']|"[^"]*"|'[^']*')*>/g)) {
    for (const attr of tag[0].matchAll(/\s((?:xlink:)?href|src|style)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+))/gi)) {
      const value = htmlEntities(attr[2] ?? attr[3] ?? attr[4]);
      // Only deliberate, user-followed support links may leave the offline game.
      if (/^<a\s/i.test(tag[0]) && attr[1].toLowerCase() === 'href' && supportLinks.has(value)) continue;
      if (attr[1].toLowerCase() === 'style') checkCSS(value, check, file);
      else check(value);
    }
  }
}

export async function validateFolder(directory) {
  const files = await filesUnder(directory);
  validateLayout(files);
  const names = new Set(files.map(file => file.path));
  for (const { path: file } of files) {
    if (!/\.(?:html?|css|[cm]?js|svg|json|webmanifest|txt)$/i.test(file)) continue;
    const source = utf8.decode(await readFile(path.join(directory, file)));
    if (/wss?:\/\/|discord|\bnetwork\//i.test(source)) throw new Error(file + ': forbidden network reference');
    const check = referenceValidator(file, names);
    if (/\.(?:html?|svg)$/i.test(file)) checkMarkup(source, file, check);
    if (/\.css$/i.test(file)) checkCSS(source, check, file);
    if (/\.[cm]?js$/i.test(file)) checkJS(source, file, check);
  }
  return files;
}
