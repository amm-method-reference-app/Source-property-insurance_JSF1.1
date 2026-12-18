#!/usr/bin/env node
/**
 * Reproducible line counter for the JSF 1.1 project.
 * Usage: node tools/count_loc.js [--json] [--out file]
 *
 * Counted as source (the 8,500-11,500 reference range applies to these):
 *   app  = src/java/**.java
 *   test = test/java/**.java
 * Reported separately, not source:
 *   pages   = web/**.jsp and web/**.jspf (JSF views: markup plus JSF tags)
 *   markup  = web/WEB-INF/*.xml, build.xml
 *   css     = web/css/*.css
 *   sql     = sql/*.sql
 *   config  = config/*.example
 *   tooling = tools/*.js, scripts/*.ps1
 *
 * "physical" = every line. "code" = non-blank lines that are not comment-only.
 *   Java and JS: // line comments and block comments are comments; a lexer skips string and char literals,
 *   so "//" inside a string is code. A line with code and a trailing comment counts as code.
 *   JSP: <%-- --%> and <!-- --> are comments. XML: <!-- --> are comments. CSS: block comments.
 *   SQL: lines starting with -- and block comments.
 * Test methods: "static void test..." declarations and t.begin(...) calls are both reported; these are
 * counts of declarations, not passes. Nothing in this project has been run.
 */
'use strict';
const fs = require('fs');
const path = require('path');

const ROOT = path.resolve(__dirname, '..');

function splitLines(text) {
  text = text.replace(/^﻿/, '');
  const lines = text.split(/\r?\n/);
  if (lines.length && lines[lines.length - 1] === '') lines.pop();
  return lines;
}

/** C-family lexer: block and line comments, string and char literals. */
function countCLike(lines) {
  let inBlock = false;
  let code = 0;
  for (const s of lines) {
    let hasCode = false;
    let i = 0;
    while (i < s.length) {
      if (inBlock) {
        const close = s.indexOf('*/', i);
        if (close < 0) { i = s.length; break; }
        inBlock = false; i = close + 2; continue;
      }
      const c = s[i];
      if (c === '/' && s[i + 1] === '*') { inBlock = true; i += 2; continue; }
      if (c === '/' && s[i + 1] === '/') break;
      if (c === '"' || c === "'" || c === '`') {
        hasCode = true;
        const q = c; i++;
        while (i < s.length && s[i] !== q) { if (s[i] === '\\') i++; i++; }
        i++; continue;
      }
      if (!/\s/.test(c)) hasCode = true;
      i++;
    }
    if (hasCode) code++;
  }
  return { physical: lines.length, code };
}

/** Markup with delimited comments, for example <%-- --%> and <!-- -->. */
function countMarkup(lines, pairs) {
  let open = null;
  let code = 0;
  for (const s of lines) {
    let hasCode = false;
    let i = 0;
    while (i < s.length) {
      if (open) {
        const close = s.indexOf(open[1], i);
        if (close < 0) { i = s.length; break; }
        i = close + open[1].length; open = null; continue;
      }
      const p = pairs.find((pr) => s.startsWith(pr[0], i));
      if (p) { open = p; i += p[0].length; continue; }
      if (!/\s/.test(s[i])) hasCode = true;
      i++;
    }
    if (hasCode) code++;
  }
  return { physical: lines.length, code };
}

function countSql(lines) {
  let inBlock = false;
  let code = 0;
  for (const raw of lines) {
    const t = raw.trim();
    if (inBlock) { if (t.includes('*/')) inBlock = false; continue; }
    if (t === '' || t.startsWith('--')) continue;
    if (t.startsWith('/*')) { if (!t.includes('*/', 2)) inBlock = true; continue; }
    code++;
  }
  return { physical: lines.length, code };
}

function countHash(lines) {
  return { physical: lines.length, code: lines.filter((l) => l.trim() !== '' && !l.trim().startsWith('#')).length };
}

function walk(dir, exts, out = []) {
  const p = path.join(ROOT, dir);
  if (!fs.existsSync(p)) return out;
  fs.readdirSync(p, { withFileTypes: true }).sort((a, b) => a.name.localeCompare(b.name)).forEach((e) => {
    const rel = path.posix.join(dir, e.name);
    if (e.isDirectory()) walk(rel, exts, out);
    else if (exts.some((x) => e.name.toLowerCase().endsWith(x))) out.push(rel);
  });
  return out;
}

function main() {
  const rows = [];
  const read = (rel) => splitLines(fs.readFileSync(path.join(ROOT, rel), 'utf8'));
  const add = (kind, files, fn) => files.forEach((rel) => rows.push({ file: rel, kind, ...fn(read(rel)) }));

  add('app', walk('src/java', ['.java']), countCLike);
  add('test', walk('test/java', ['.java']), countCLike);
  add('pages', walk('web', ['.jsp', '.jspf']), (l) => countMarkup(l, [['<%--', '--%>'], ['<!--', '-->']]));
  add('markup', walk('web/WEB-INF', ['.xml']).concat(fs.existsSync(path.join(ROOT, 'build.xml')) ? ['build.xml'] : []),
    (l) => countMarkup(l, [['<!--', '-->']]));
  add('css', walk('web/css', ['.css']), countCLike);
  add('sql', walk('sql', ['.sql']), countSql);
  add('config', walk('config', ['.example']), countHash);
  add('tooling', walk('tools', ['.js']), countCLike);
  add('tooling', walk('scripts', ['.ps1']), countHash);

  const kinds = ['app', 'test', 'pages', 'markup', 'css', 'sql', 'config', 'tooling'];
  const sum = (kind) => rows.filter((r) => r.kind === kind)
    .reduce((a, r) => ({ files: a.files + 1, physical: a.physical + r.physical, code: a.code + r.code }), { files: 0, physical: 0, code: 0 });
  const totals = {};
  kinds.forEach((k) => { totals[k] = sum(k); });
  totals.source = {
    files: totals.app.files + totals.test.files,
    physical: totals.app.physical + totals.test.physical,
    code: totals.app.code + totals.test.code
  };

  let testBegins = 0;
  rows.filter((r) => r.kind === 'test').forEach((r) => {
    const t = fs.readFileSync(path.join(ROOT, r.file), 'utf8').replace(/\/\*[\s\S]*?\*\//g, '').replace(/\/\/.*$/gm, '');
    r.testBegins = (t.match(/\bt\.begin\s*\(/g) || []).length;
    testBegins += r.testBegins;
  });
  const range = { low: 8500, high: 11500 };
  const out = {
    measuredAt: new Date().toISOString(), method: 'tools/count_loc.js', totals, testBegins, range,
    withinRange: totals.source.code >= range.low && totals.source.code <= range.high, files: rows
  };

  const outIdx = process.argv.indexOf('--out');
  if (outIdx > 0) {
    fs.writeFileSync(path.resolve(process.argv[outIdx + 1]), JSON.stringify(out, null, 2) + '\n', 'utf8');
    console.log(`wrote ${process.argv[outIdx + 1]}`);
  }
  if (process.argv.includes('--json')) { process.stdout.write(JSON.stringify(out, null, 2) + '\n'); return; }
  const pad = (s, n) => String(s).padStart(n);
  console.log(`Measured ${out.measuredAt} by ${out.method}`);
  console.log('kind        files  physical      code');
  ['app', 'test', 'source'].concat(kinds.slice(2)).forEach((k) => {
    const t = totals[k];
    console.log(`${k.padEnd(11)} ${pad(t.files, 5)} ${pad(t.physical, 9)} ${pad(t.code, 9)}`);
  });
  console.log(`source code lines ${totals.source.code} vs reference range ${range.low}-${range.high}: ${out.withinRange ? 'inside' : 'outside'}`);
  console.log(`test sections (t.begin calls): ${testBegins} (declarations, not passes)`);
}

main();
