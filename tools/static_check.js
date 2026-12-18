#!/usr/bin/env node
/**
 * Heuristic static cross-reference checker for the JSF 1.1 project.
 * NOT a Java compiler, NOT a JSP/JSF engine, NOT a PostgreSQL parser. Usage:
 *   node tools/static_check.js [--out docs/static-check.json]
 *
 * Java (src/java and test/java):
 *  - JDK 1.4 source rules: generics, annotations, enhanced for, StringBuilder, enums, varargs, static import,
 *    String.format, String.contains and similar later-release APIs (the last group are warnings)
 *  - every use of a project class (static call or "new") has an import or the same package
 *  - Class.method(...) calls on project classes: the method exists and some overload takes that many arguments
 *  - Const.NAME references exist; permission and error-code literals are known
 *  - SQL string literals (also concatenated): tables, qualified columns, INSERT column lists, UPDATE SET columns,
 *    enum literals against schema CHECK, placeholder count against the Object[] passed, sequences exist
 *  - new Date() / currentTimeMillis only in Clock; no password argument to Audit
 *  - service methods take Ctx first and call Authz.require (or are *InTx helpers)
 *  - brace balance per file
 * Web (web/):
 *  - web.xml and faces-config.xml: classes exist, navigation targets exist, XML tags balance
 *  - JSP pages: includes and link targets exist, JSF tags balance, #{bean.member} resolves to a getter, setter or method,
 *    commandButton/commandLink action outcomes exist in navigation rules or in a bean, h:form carries a token field,
 *    escape="false" is flagged
 * Other: config example holds no credential value; tests are registered in TestRunner.
 * The limits of this check are listed in docs/STATUS.md.
 */
'use strict';
const fs = require('fs');
const path = require('path');

const ROOT = path.resolve(__dirname, '..');
const errors = [];
const reviewed = [];
let titleScriptlets = 0;
const warnings = [];
const err = (f, line, msg) => errors.push(`${f}:${line}: ${msg}`);
const warn = (f, line, msg) => warnings.push(`${f}:${line}: ${msg}`);

function walk(dir, exts, out = []) {
  const p = path.join(ROOT, dir);
  if (!fs.existsSync(p)) return out;
  fs.readdirSync(p, { withFileTypes: true }).forEach((e) => {
    const rel = path.posix.join(dir, e.name);
    if (e.isDirectory()) walk(rel, exts, out);
    else if (exts.some((x) => e.name.toLowerCase().endsWith(x))) out.push(rel);
  });
  return out;
}
const rawOf = (rel) => fs.readFileSync(path.join(ROOT, rel), 'utf8').replace(/^﻿/, '');
const lineAt = (text, idx) => text.slice(0, idx).split('\n').length;
const exists = (rel) => fs.existsSync(path.join(ROOT, rel));

// ------------------------------------------------------------------ schema
const schemaText = rawOf('sql/schema.sql');
const tables = {};
const enums = {};
const sequences = new Set();
(function parseSchema() {
  let m;
  const sre = /CREATE\s+SEQUENCE\s+(\w+)/gi;
  while ((m = sre.exec(schemaText))) sequences.add(m[1].toLowerCase());
  const re = /CREATE\s+TABLE\s+(\w+)\s*\(/gi;
  while ((m = re.exec(schemaText))) {
    const name = m[1].toLowerCase();
    let depth = 1;
    let i = re.lastIndex;
    const start = i;
    while (i < schemaText.length && depth > 0) { const c = schemaText[i]; if (c === '(') depth++; else if (c === ')') depth--; i++; }
    const body = schemaText.slice(start, i - 1);
    const cols = new Set();
    let d = 0;
    let cur = '';
    const parts = [];
    for (const c of body) {
      if (c === '(') d++;
      if (c === ')') d--;
      if (c === ',' && d === 0) { parts.push(cur); cur = ''; } else cur += c;
    }
    parts.push(cur);
    parts.forEach((p) => {
      const t = p.replace(/--.*$/gm, '').trim();
      const w = t.split(/\s+/)[0].toLowerCase();
      if (!w || ['check', 'primary', 'unique', 'foreign', 'constraint'].includes(w)) return;
      cols.add(w);
    });
    tables[name] = cols;
    const ce = /CHECK\s*\(\s*(\w+)\s+IN\s*\(([^)]*)\)\s*\)/gi;
    let c;
    while ((c = ce.exec(body))) {
      const set = enums[c[1].toLowerCase()] || new Set();
      c[2].split(',').forEach((v) => set.add(v.trim().replace(/^'|'$/g, '')));
      enums[c[1].toLowerCase()] = set;
    }
  }
})();

const ERROR_FACTORIES = new Set(['validation', 'denied', 'notFound', 'conflict', 'state', 'limit', 'session']);
const PERMISSIONS = new Set(('customer.read customer.write policy.read policy.write underwriting.decide claim.read claim.write claim.reserve ' +
  'claim.pay billing.read billing.write refund.approve reinsurance.manage document.write task.write report.read admin.manage audit.read job.run').split(' '));
const SQL_KEYWORDS = new Set(['where', 'inner', 'left', 'right', 'outer', 'join', 'on', 'order', 'group', 'set', 'values', 'having', 'union',
  'and', 'or', 'select', 'distinct', 'as', 'cross', 'full', 'with', 'from', 'into', 'limit', 'offset', 'using', 'null', 'not', 'in', 'exists', 'is', 'case', 'when', 'then', 'else', 'end']);

// ------------------------------------------------------------------ java parsing
/** Blank out comments and string/char literals (length preserved). Returns {code, withStrings}. */
function lex(text) {
  const code = text.split('');
  const noComments = text.split('');
  let i = 0;
  const blank = (arr, a, b) => { for (let k = a; k < b; k++) if (arr[k] !== '\n') arr[k] = ' '; };
  while (i < text.length) {
    const c = text[i];
    const n = text[i + 1];
    if (c === '/' && n === '*') { const e = text.indexOf('*/', i + 2); const end = e < 0 ? text.length : e + 2; blank(code, i, end); blank(noComments, i, end); i = end; continue; }
    if (c === '/' && n === '/') { let e = text.indexOf('\n', i); if (e < 0) e = text.length; blank(code, i, e); blank(noComments, i, e); i = e; continue; }
    if (c === '"' || c === "'") {
      let j = i + 1;
      while (j < text.length && text[j] !== c) { if (text[j] === '\\') j++; j++; }
      blank(code, i + 1, j);
      i = j + 1; continue;
    }
    i++;
  }
  return { code: code.join(''), withStrings: noComments.join('') };
}

const javaFiles = walk('src/java', ['.java']).concat(walk('test/java', ['.java']));
const classes = {}; // simple name -> {file, pkg, methods: {name: [{params, static, access}]}, fields:Set, isTest}
const jtext = {};
const jcode = {};

function splitTop(s) {
  const out = [];
  let d = 0;
  let cur = '';
  for (const c of s) {
    if ('([{<'.includes(c)) d++;
    if (')]}>'.includes(c)) d--;
    if (c === ',' && d === 0) { out.push(cur); cur = ''; } else cur += c;
  }
  if (cur.trim() !== '') out.push(cur);
  return out;
}

javaFiles.forEach((f) => {
  const raw = rawOf(f);
  const lx = lex(raw);
  jtext[f] = lx.withStrings;
  jcode[f] = lx.code;
  const code = lx.code;
  const pkg = (code.match(/\bpackage\s+([\w.]+)\s*;/) || [])[1] || '';
  const cm = code.match(/\b(?:public\s+|final\s+|abstract\s+)*(class|interface)\s+(\w+)/);
  if (!cm) { err(f, 1, 'no class or interface declaration'); return; }
  const name = cm[2];
  if (path.posix.basename(f, '.java') !== name) err(f, 1, `file name does not match class ${name}`);
  const info = { file: f, pkg, name, methods: Object.create(null), fields: new Set(), isTest: /^test\//.test(f), nested: new Set() };
  // nested type names
  let nm;
  const nre = /\b(?:class|interface)\s+(\w+)/g;
  while ((nm = nre.exec(code))) if (nm[1] !== name) info.nested.add(nm[1]);
  // members at depth 1 (inside the top-level type) and depth 2 for nested members are ignored
  let depth = 0;
  let start = 0;
  const topOpen = code.indexOf('{', cm.index);
  for (let i = topOpen; i < code.length; i++) {
    const c = code[i];
    if (c === '{') {
      if (depth === 1) {
        const head = code.slice(start, i).trim();
        const initM = head.match(/(\w+)\s*(?:\[\s*\]\s*)*=\s*(?:new\s+[\w.]+\s*(?:\[\s*\]\s*)*)?$/);
        if (initM && !/\(/.test(head.split('=')[0])) info.fields.add(initM[1]);
        const mm =head.match(/^((?:\w+\s+)*)([\w.\[\]]+\s+)?(\w+)\s*\(([\s\S]*)\)\s*(?:throws\s+[\w.,\s]+)?$/);
        if (mm && !/^(if|for|while|switch|catch|synchronized|else|try|static)$/.test(mm[3])) {
          const mods = mm[1] || '';
          const params = splitTop(mm[4]).map((p) => p.trim()).filter(Boolean);
          const isCtor = !mm[2] && mm[3] === name;
          const key = isCtor ? '<init>' : mm[3];
          (info.methods[key] = info.methods[key] || []).push({
            params: params.length, types: params.map((p) => p.replace(/\bfinal\s+/, '').split(/\s+/)[0]), static: /\bstatic\b/.test(mods) || /\bstatic\s+/.test(mm[2] || ''),
            access: /\bprivate\b/.test(mods) ? 'private' : /\bpublic\b/.test(mods) ? 'public' : /\bprotected\b/.test(mods) ? 'protected' : 'package',
            line: lineAt(code, start + (code.slice(start, i).search(/\S/))), body: null, bodyStart: i
          });
        }
      }
      depth++;
      if (depth === 2) { /* body start recorded above */ }
    } else if (c === '}') {
      depth--;
      if (depth === 1) start = i + 1;
      if (depth === 0) {
        if (i < code.length - 1 && /\S/.test(code.slice(i + 1))) { /* extra top-level code; ignore */ }
      }
    } else if (c === ';' && depth === 1) {
      const decl = code.slice(start, i).trim();
      const fm = decl.match(/(\w+)\s*(?:=[\s\S]*)?$/);
      if (fm && !/\(/.test(decl.split('=')[0])) info.fields.add(fm[1]);
      start = i + 1;
    }
  }
  // fill method bodies
  Object.keys(info.methods).forEach((k) => {
    info.methods[k].forEach((m) => {
      let d = 0;
      let i = m.bodyStart;
      for (; i < code.length; i++) { if (code[i] === '{') d++; else if (code[i] === '}') { d--; if (d === 0) break; } }
      m.body = code.slice(m.bodyStart, i + 1);
      m.bodyEnd = i;
    });
  });
  if (classes[name]) err(f, 1, `duplicate class name ${name} (also in ${classes[name].file})`);
  classes[name] = info;
});

// ------------------------------------------------------------------ java checks
const FORBIDDEN = [
  [/\b(?:List|Map|Set|ArrayList|HashMap|HashSet|Iterator|Collection|LinkedList|TreeMap|Vector|Class)\s*<[\w?\s,<>\[\].]*>/g, 'generics are not allowed in JDK 1.4 source'],
  [/\bStringBuilder\b/g, 'StringBuilder is JDK 5 (use StringBuffer)'],
  [/@\w+/g, 'annotations are JDK 5'],
  [/\bfor\s*\(\s*(?:final\s+)?[\w.\[\]<>]+\s+\w+\s*:\s*[^;)]+\)/g, 'enhanced for is JDK 5'],
  [/\benum\s+\w+/g, 'enum is JDK 5'],
  [/\bimport\s+static\b/g, 'static import is JDK 5'],
  [/\bString\.format\s*\(/g, 'String.format is JDK 5'],
  [/\.\.\.\s*\w+\s*[,)]/g, 'varargs are JDK 5'],
  [/\btry\s*\(/g, 'try-with-resources is JDK 7'],
  [/\bjava\.nio\.file\b|\bjava\.util\.Objects\b/g, 'JDK 7 class'],
  [/\b(?:Integer|Long)\.valueOf\s*\(\s*(?:\d|[a-z]\w*\s*\))/g, 'valueOf(primitive) is JDK 5 (use new Integer/Long)'],
  [/\bBoolean\.parseBoolean\b|\bSystem\.nanoTime\b|\bCollections\.empty(?:List|Map|Set)\b|\bThread\.getId\b/g, 'later-release API'],
  [/\.isEmpty\s*\(\s*\)\s*\)?\s*[;&|)]/g, null] // handled below as warning
];
function checkJavaRules(f) {
  const code = jcode[f];
  FORBIDDEN.forEach(([re, msg]) => {
    if (!msg) return;
    re.lastIndex = 0;
    let m;
    while ((m = re.exec(code))) err(f, lineAt(code, m.index), `${msg}: ${m[0].trim().slice(0, 40)}`);
  });
  let m;
  const wre = /\.(isEmpty|contains|replace)\s*\(/g;
  while ((m = wre.exec(code))) {
    const pre = code.slice(Math.max(0, m.index - 40), m.index);
    if (m[1] === 'isEmpty' && /(rows|list|names|params|items|out|result\w*|keys|ids)\s*$/i.test(pre)) continue;
    if (m[1] === 'contains' && /(set|map|list|keys|names|ids)\w*\s*$/i.test(pre)) continue;
    if (m[1] === 'replace') continue;
    warn(f, lineAt(code, m.index), `.${m[1]}( may be a JDK 5 String method; collections are fine`);
  }
  // brace balance
  let d = 0;
  for (const c of code) { if (c === '{') d++; else if (c === '}') d--; if (d < 0) break; }
  if (d !== 0) err(f, 1, 'braces do not balance');
  let p = 0;
  for (const c of code) { if (c === '(') p++; else if (c === ')') p--; if (p < 0) break; }
  if (p !== 0) err(f, 1, 'parentheses do not balance');
}

function importsOf(f) {
  const set = new Set();
  const re = /\bimport\s+([\w.]+)(\.\*)?\s*;/g;
  let m;
  while ((m = re.exec(jcode[f]))) set.add(m[2] ? m[1] + '.*' : m[1]);
  return set;
}

function checkUses(f) {
  const info = classes[path.posix.basename(f, '.java')];
  if (!info) return;
  const code = jcode[f];
  const imports = importsOf(f);
  // imports must resolve
  imports.forEach((imp) => {
    if (!imp.startsWith('demo.pi.')) return;
    if (imp.endsWith('.*')) return;
    const simple = imp.split('.').pop();
    const c = classes[simple];
    if (!c || c.pkg + '.' + simple !== imp) err(f, 1, `import ${imp} does not resolve to a project class`);
  });
  const seen = new Set();
  const re = /\b([A-Z][A-Za-z0-9_]*)\b/g;
  let m;
  while ((m = re.exec(code))) {
    const n = m[1];
    const c = classes[n];
    if (!c || seen.has(n) || n === info.name || info.nested.has(n)) continue;
    // a type used in code; must be in the same package or imported
    const prior = code.slice(Math.max(0, m.index - 1), m.index);
    if (prior === '.' ) continue; // qualified or member
    if (c.pkg === info.pkg) { seen.add(n); continue; }
    if (imports.has(c.pkg + '.' + n) || imports.has(c.pkg + '.*')) { seen.add(n); continue; }
    if (new RegExp('demo\\.pi\\.' + c.pkg.replace('demo.pi.', '') + '\\.' + n).test(code)) { seen.add(n); continue; }
    seen.add(n);
    err(f, lineAt(code, m.index), `${n} (package ${c.pkg}) is used without an import`);
  }
  // Class.method( calls
  const cre = /\b([A-Z][A-Za-z0-9_]*)\.([a-zA-Z_]\w*)\s*\(/g;
  while ((m = cre.exec(code))) {
    const c = classes[m[1]];
    if (!c) continue;
    if (/^[A-Z]/.test(m[2])) continue; // nested type used with new, e.g. new TestBase.Action()
    const line = lineAt(code, m.index);
    const callArgs = argsAt(code, cre.lastIndex);
    const ms = c.methods[m[2]];
    if (!ms) { err(f, line, `${m[1]} has no method ${m[2]}`); continue; }
    const ok = ms.some((x) => x.params === callArgs.length);
    if (!ok) err(f, line, `${m[1]}.${m[2]} called with ${callArgs.length} argument(s); declared: ${ms.map((x) => x.params).join(' or ')}`);
    const vis = ms.filter((x) => x.params === callArgs.length);
    if (vis.length && vis.every((x) => x.access === 'private') && c.file !== f) err(f, line, `${m[1]}.${m[2]} is private`);
    if (vis.length && vis.every((x) => x.access === 'package') && c.pkg !== info.pkg) err(f, line, `${m[1]}.${m[2]} is not public`);
    if (vis.length && vis.every((x) => !x.static) && !/^[a-z]/.test(m[1]) && c.methods[m[2]] && !isInstanceCtxOK(code, m.index)) {
      /* instance method called through a class name: only flag for classes we know are static-only */
      if (['Money', 'Clock', 'Csv', 'Validate', 'Hex', 'Audit', 'Authz', 'Db', 'Row', 'Const', 'Log'].includes(m[1])) err(f, line, `${m[1]}.${m[2]} is not static`);
    }
  }
  // new Class( constructor arity
  const nre = /\bnew\s+([A-Z]\w*)\s*\(/g;
  while ((m = nre.exec(code))) {
    const c = classes[m[1]];
    if (!c) continue;
    const callArgs = argsAt(code, nre.lastIndex);
    const ctors = c.methods['<init>'];
    if (!ctors) { if (callArgs.length) err(f, lineAt(code, m.index), `${m[1]} has no constructor taking ${callArgs.length} argument(s)`); continue; }
    if (!ctors.some((x) => x.params === callArgs.length)) err(f, lineAt(code, m.index), `${m[1]} constructor called with ${callArgs.length} argument(s); declared: ${ctors.map((x) => x.params).join(' or ')}`);
  }
  // Const.X references
  const kre = /\bConst\.([A-Za-z_]\w*)/g;
  while ((m = kre.exec(code))) {
    if (!classes.Const.fields.has(m[1])) err(f, lineAt(code, m.index), `Const has no member ${m[1]}`);
  }
}
function isInstanceCtxOK() { return false; }

function argsAt(code, idx) {
  const args = [];
  let d = 1;
  let cur = '';
  for (let i = idx; i < code.length && d > 0; i++) {
    const c = code[i];
    if (c === '"') { // copy a string literal whole so brackets and commas inside it are not counted
      let j = i + 1;
      while (j < code.length && code[j] !== '"') { if (code[j] === '\\') j++; j++; }
      cur += code.slice(i, j + 1);
      i = j;
      continue;
    }
    if ('([{'.includes(c)) d++;
    if (')]}'.includes(c)) { d--; if (d === 0) break; }
    if (c === ',' && d === 1) { args.push(cur); cur = ''; continue; }
    cur += c;
  }
  if (cur.trim() !== '' || args.length) args.push(cur);
  return args;
}

/** Read the operand of a "+" chain starting at idx; returns {text, end, literal}. */
function sqlChains(f) {
  const text = jtext[f];
  const out = [];
  const lre = /"((?:[^"\\\n]|\\.)*)"/g;
  let m;
  let skipUntil = -1;
  while ((m = lre.exec(text))) {
    if (m.index < skipUntil) continue;
    if (!/^\s*(select|insert\s+into|update|delete\s+from)\b/i.test(m[1])) continue;
    let sql = m[1];
    let i = lre.lastIndex;
    let dynamic = false;
    for (;;) {
      const rest = text.slice(i);
      const pm = rest.match(/^\s*\+\s*/);
      if (!pm) break;
      i += pm[0].length;
      const lit = text.slice(i).match(/^"((?:[^"\\\n]|\\.)*)"/);
      if (lit) { sql += lit[1]; i += lit[0].length; continue; }
      // an expression operand: up to the next top-level "+", ",", ";" or ")"
      let d = 0;
      let j = i;
      for (; j < text.length; j++) {
        const c = text[j];
        if ('([{'.includes(c)) d++;
        if (')]}'.includes(c)) { if (d === 0) break; d--; }
        if ((c === '+' || c === ',' || c === ';') && d === 0) break;
      }
      sql += ' __X__ ';
      dynamic = true;
      i = j;
    }
    skipUntil = i;
    out.push({ sql, dynamic, start: m.index, end: i, line: lineAt(text, m.index) });
    lre.lastIndex = i;
  }
  return out;
}

function checkSql(f) {
  const text = jtext[f];
  sqlChains(f).forEach((q) => {
    const line = q.line;
    if (!/^\s*(select\s|insert\s+into\s|update\s+\w+\s+set\s|delete\s+from\s|lock\s+table\s|(create|drop|alter)\s+(table|sequence)\s)/i.test(q.sql)) return; // ordinary text, not SQL
    const lower =q.sql.replace(/\\n|\\t/g, ' ').toLowerCase().replace(/\s+/g, ' ');
    const alias = {};
    const used = [];
    const tre = /\b(from|join|into|update)\s+([a-z_][a-z0-9_]*)(?:\s+(?:as\s+)?([a-z_][a-z0-9_]*))?/g;
    let tm;
    while ((tm = tre.exec(lower))) {
      const name = tm[2];
      if (SQL_KEYWORDS.has(name) || name === '__x__') continue;
      if (!tables[name]) { err(f, line, `SQL: unknown table "${name}"`); continue; }
      used.push(name);
      alias[name] = name;
      if (tm[3] && !SQL_KEYWORDS.has(tm[3])) alias[tm[3]] = name;
    }
    const colOk = (t, c) => tables[t] && (c === '*' || tables[t].has(c));
    const qual = /\b([a-z_][a-z0-9_]*)\.([a-z_][a-z0-9_]*|\*)/g;
    let qm;
    while ((qm = qual.exec(lower))) if (alias[qm[1]] && !colOk(alias[qm[1]], qm[2])) err(f, line, `SQL: table ${alias[qm[1]]} has no column "${qm[2]}"`);
    const ins = /insert\s+into\s+([a-z_][a-z0-9_]*)\s*\(([^)]*)\)\s*values\s*\(([\s\S]*)\)\s*$/.exec(lower);
    if (ins && tables[ins[1]]) {
      const cols = ins[2].split(',').map((c) => c.trim()).filter(Boolean);
      cols.forEach((c) => { if (!tables[ins[1]].has(c)) err(f, line, `SQL INSERT: table ${ins[1]} has no column "${c}"`); });
      const vals = splitTop(ins[3]);
      if (vals.length !== cols.length) err(f, line, `SQL INSERT into ${ins[1]}: ${cols.length} columns but ${vals.length} values`);
    }
    const upd = /^update\s+([a-z_][a-z0-9_]*)\s+set\s+(.*?)(?:\s+where\s|$)/.exec(lower);
    if (upd && tables[upd[1]]) {
      splitTop(upd[2]).forEach((p) => {
        const c = (p.match(/^\s*([a-z_][a-z0-9_]*)\s*=/) || [])[1];
        if (c && !tables[upd[1]].has(c)) err(f, line, `SQL UPDATE: table ${upd[1]} has no column "${c}"`);
      });
    }
    if (used.length) {
      const cre = /(?:^|[\s(,])([a-z_][a-z0-9_]*)\s*(?:=|<>|>=|<=|>|<|like|in)\s*(?:\?|'|\()/g;
      let cm;
      while ((cm = cre.exec(lower))) {
        const c = cm[1];
        if (SQL_KEYWORDS.has(c) || ['upper', 'lower', 'count', 'sum', 'max', 'min', 'coalesce', 'length', 'exists', 'interval'].includes(c)) continue;
        if (!used.some((t) => tables[t].has(c))) err(f, line, `SQL: column "${c}" is not in ${used.join(', ')}`);
      }
    }
    const ere = /\b([a-z_][a-z0-9_]*)\s*(=|<>)\s*'([^']*)'/g;
    let em;
    while ((em = ere.exec(lower))) {
      const set = enums[em[1]];
      if (set && ![...set].some((v) => v.toLowerCase() === em[3])) err(f, line, `SQL: value '${em[3]}' is not allowed for ${em[1]} by the schema CHECK`);
    }
    const inre = /\b([a-z_][a-z0-9_]*)\s+in\s*\(([^)]*)\)/g;
    let im;
    while ((im = inre.exec(lower))) {
      const set = enums[im[1]];
      if (!set) continue;
      (im[2].match(/'[^']*'/g) || []).forEach((v) => { if (![...set].some((x) => x.toLowerCase() === v.slice(1, -1))) err(f, line, `SQL: value ${v} is not allowed for ${im[1]} by the schema CHECK`); });
    }
    const nv = /nextval\('([a-z_]+)'\)/.exec(lower);
    if (nv && !sequences.has(nv[1])) err(f, line, `SQL: unknown sequence ${nv[1]}`);
    // placeholder count versus Object[] literal
    if (!q.dynamic) {
      const holes = (q.sql.match(/\?/g) || []).length;
      const after = text.slice(q.end, q.end + 400);
      const am = after.match(/^\s*,\s*new\s+Object\s*\[\s*\]\s*\{/);
      if (am) {
        const arr = argsAt(text, q.end + am[0].length - 0);
        // argsAt starts inside the "{": it treats the first unmatched closer as the end
        const n = arr.length;
        if (n !== holes) err(f, line, `SQL has ${holes} placeholder(s) but ${n} parameter(s) are passed`);
      } else if (/^\s*,\s*new\s+Object\s*\[\s*0\s*\]/.test(after) && holes !== 0) {
        err(f, line, `SQL has ${holes} placeholder(s) but no parameters are passed`);
      }
    }
  });
  // sequence names passed to nextId / nextRef
  const sre = /\b(?:nextId|nextRef)\s*\(\s*"([a-z_]+)"/g;
  let m;
  while ((m = sre.exec(text))) if (!sequences.has(m[1])) err(f, lineAt(text, m.index), `unknown sequence ${m[1]}`);
}

function checkJavaMisc(f) {
  const code = jcode[f];
  const text = jtext[f];
  const base = path.posix.basename(f);
  let m;
  if (!/^test\//.test(f) && base !== 'Clock.java') {
    const re = /\bnew\s+Date\s*\(\s*\)|\bSystem\.currentTimeMillis\s*\(|\bnew\s+java\.util\.Date\s*\(\s*\)/g;
    while ((m = re.exec(code))) err(f, lineAt(code, m.index), 'wall-clock time used outside Clock (use Clock.now())');
  }
  const ere = /PiException\.(\w+)\s*\(/g;
  while ((m = ere.exec(code))) {
    if (!ERROR_FACTORIES.has(m[1]) && !/^[A-Z_]+$/.test(m[1])) { if (!classes.PiException.methods[m[1]]) err(f, lineAt(code, m.index), `unknown PiException factory ${m[1]}`); }
  }
  const sre = /"([a-z]+\.[a-z]+)"/g;
  while ((m = sre.exec(text))) {
    if (/^(customer|policy|underwriting|claim|billing|refund|reinsurance|document|task|report|admin|audit|job)\./.test(m[1]) && !PERMISSIONS.has(m[1]) && m[1] !== 'job.user') {
      err(f, lineAt(text, m.index), `unknown permission ${m[1]}`);
    }
  }
  const are = /\bAudit\.\w+\s*\(([^;]*)\)\s*;/g;
  while ((m = are.exec(code))) if (/\bpassword\b|\bpw\b/i.test(m[1])) err(f, lineAt(code, m.index), 'password-like value passed to Audit');
  const lre = /\bLog\.\w+\s*\(([^;]*)\)\s*;/g;
  while ((m = lre.exec(code))) if (/\bpassword\b/i.test(m[1])) err(f, lineAt(code, m.index), 'password-like value passed to Log');
  if (/password\s*=\s*"[^"]{3,}"/i.test(text) && !/^test\//.test(f)) err(f, 1, 'string literal assigned to a password variable');
  if (/jdbc:[a-z]+:\/\/[^"]*:[^"@]*@/.test(text)) err(f, 1, 'JDBC URL carries a credential');
}

function checkServices() {
  Object.values(classes).forEach((c) => {
    if (!/\/service\/[^/]+Service\.java$/.test(c.file) && !/\/rating\/RatingService\.java$/.test(c.file)) return;
    Object.keys(c.methods).forEach((n) => {
      c.methods[n].forEach((m) => {
        if (n === '<init>' || m.access !== 'public' || !m.static) return;
        const first = m.types[0];
        const inTx = /InTx$/.test(n) || first === 'Tx';
        if (first !== 'Ctx' && !inTx && !/^(isMoratorium|calculate|riskScore)$/.test(n)) err(c.file, m.line, `public service method ${n} does not take Ctx (or Tx) first`);
        // delegation to a private helper of the same class that itself calls Authz.require
        const viaHelper = Object.keys(c.methods).some((k) => k !== n && k !== '<init>' && new RegExp('\\b' + k + '\\s*\\(').test(m.body)
          && c.methods[k].some((h) => /Authz\.require/.test(h.body || '')));
        if (first === 'Ctx' && !viaHelper && !/Authz\.require|Authz\.has|AuthService|\w+Service\.\w+\s*\(/.test(m.body) && !/^(listLookup|dashboard)$/.test(n)) {
          warn(c.file, m.line, `${n}: no Authz.require call and no delegation found`);
        }
        if (first === 'Ctx') {
          const q = m.body.search(/\btx\.(query|queryOne|queryLong|update)\s*\(/);
          const r = m.body.search(/Authz\.require\s*\(/);
          if (r >= 0 && q >= 0 && q < r) warn(c.file, m.line, `${n}: a query appears before Authz.require`);
          if (/Db\.begin\s*\(/.test(m.body) && !/\.rollback\s*\(/.test(m.body) && /\btx\.update\s*\(|\bAudit\.|InTx\s*\(/.test(m.body)) warn(c.file, m.line, `${n}: Db.begin without a rollback path`);
          if (/Db\.begin\s*\(/.test(m.body) && !/\.close\s*\(/.test(m.body)) err(c.file, m.line, `${n}: Db.begin without tx.close()`);
        }
      });
    });
  });
}

function checkTestRegistration() {
  const runner = jtext['test/java/demo/pi/tests/TestRunner.java'] || '';
  Object.values(classes).filter((c) => c.isTest).forEach((c) => {
    if (['TestBase', 'TestRunner'].includes(c.name)) return;
    if (!c.methods.run) err(c.file, 1, `test class ${c.name} has no run(TestBase) method`);
    if (!new RegExp('\\b' + c.name + '\\.run\\s*\\(').test(runner)) err(c.file, 1, `test class ${c.name} is not run by TestRunner`);
  });
}

// ------------------------------------------------------------------ web
const xmlFiles = walk('web', ['.xml']);
function xmlBalance(f, t) {
  const stack = [];
  const re = /<(\/?)([A-Za-z][\w:.-]*)((?:"[^"]*"|'[^']*'|[^>"'])*?)(\/?)>/g;
  const stripped = t.replace(/<!--[\s\S]*?-->/g, (s) => s.replace(/[^\n]/g, ' ')).replace(/<!DOCTYPE[^>]*>/g, '').replace(/<\?[\s\S]*?\?>/g, '');
  let m;
  while ((m = re.exec(stripped))) {
    if (m[4] === '/') continue;
    if (m[1] === '/') {
      const top = stack.pop();
      if (!top || top.n !== m[2]) { err(f, lineAt(stripped, m.index), `</${m[2]}> does not match ${top ? '<' + top.n + '> from line ' + top.l : 'any open tag'}`); return; }
    } else stack.push({ n: m[2], l: lineAt(stripped, m.index) });
  }
  if (stack.length) err(f, stack[stack.length - 1].l, `<${stack[stack.length - 1].n}> never closed`);
}

const beans = {}; // name -> {cls, scope}
const outcomes = new Set();
const navViews = new Set();
function hasSetter(cl, name) {
  const seen = new Set();
  let cur = cl;
  while (cur && !seen.has(cur.name)) {
    seen.add(cur.name);
    if (cur.methods[name]) return true;
    const ext = (jcode[cur.file].match(/\bclass\s+\w+\s+extends\s+(\w+)/) || [])[1];
    cur = ext ? classes[ext] : null;
  }
  return false;
}
function checkXml() {
  xmlFiles.forEach((f) => {
    const t = rawOf(f);
    xmlBalance(f, t);
    const stripped = t.replace(/<!--[\s\S]*?-->/g, '');
    let m;
    const cre = /<(?:managed-bean-class|filter-class|servlet-class|listener-class|converter-class|validator-class)>\s*([\w.]+)\s*</g;
    while ((m = cre.exec(stripped))) {
      const simple = m[1].split('.').pop();
      const c = classes[simple];
      if (/^(javax\.faces|com\.sun\.faces)\./.test(m[1])) continue; // third-party jar in lib/, not in the source tree
      if (!c || c.pkg + '.' + simple !== m[1]) err(f, lineAt(stripped, m.index), `class ${m[1]} does not exist in the source tree`);
    }
    if (/faces-config\.xml$/.test(f)) {
      const bre = /<managed-bean>([\s\S]*?)<\/managed-bean>/g;
      while ((m = bre.exec(stripped))) {
        const n = (m[1].match(/<managed-bean-name>\s*(\w+)\s*</) || [])[1];
        const c = (m[1].match(/<managed-bean-class>\s*([\w.]+)\s*</) || [])[1];
        const s = (m[1].match(/<managed-bean-scope>\s*(\w+)\s*</) || [])[1];
        if (!n || !c || !s) { err(f, lineAt(stripped, m.index), 'managed bean needs name, class and scope'); continue; }
        if (!/^(request|session|application|none)$/.test(s)) err(f, lineAt(stripped, m.index), `bad scope ${s}`);
        if (beans[n]) err(f, lineAt(stripped, m.index), `duplicate managed bean ${n}`);
        beans[n] = { cls: c.split('.').pop(), scope: s };
        const pre = /<managed-property>\s*<property-name>\s*(\w+)\s*</g;
        let pm;
        while ((pm = pre.exec(m[1]))) {
          const cl = classes[c.split('.').pop()];
          if (cl && !hasSetter(cl, 'set' + pm[1][0].toUpperCase() + pm[1].slice(1))) err(f, lineAt(stripped, m.index), `${c} has no setter for managed property ${pm[1]}`);
        }
      }
      const ore = /<from-outcome>\s*([^<\s]+)\s*</g;
      while ((m = ore.exec(stripped))) outcomes.add(m[1]);
      const vre = /<to-view-id>\s*([^<\s]+)\s*</g;
      while ((m = vre.exec(stripped))) {
        const v = m[1].replace(/^\//, '').replace(/\.faces$/, '.jsp');
        navViews.add(v);
        if (!exists('web/' + v)) err(f, lineAt(stripped, m.index), `navigation target ${m[1]} has no page`);
      }
    }
    if (/web\.xml$/.test(f)) {
      const wre = /<welcome-file>\s*([^<\s]+)\s*</g;
      while ((m = wre.exec(stripped))) if (!exists('web/' + m[1])) err(f, lineAt(stripped, m.index), `welcome file ${m[1]} not found`);
      const lre = /<location>\s*\/([^<\s]+)\s*</g;
      while ((m = lre.exec(stripped))) if (!exists('web/' + m[1])) err(f, lineAt(stripped, m.index), `error page ${m[1]} not found`);
    }
  });
}

function returnedOutcomes() {
  const set = new Set();
  Object.values(classes).filter((c) => /\/web\//.test(c.file)).forEach((c) => {
    const re = /\breturn\s+"([^"]*)"\s*;/g;
    let m;
    while ((m = re.exec(jtext[c.file]))) set.add(m[1]);
    const nre = /\bnavigate\w*\s*\(\s*"([^"]+)"/g;
    while ((m = nre.exec(jtext[c.file]))) set.add(m[1]);
  });
  return set;
}

const jspFiles = walk('web', ['.jsp', '.jspf']);
function memberExists(cls, prop) {
  const c = classes[cls];
  if (!c) return false;
  const cap = prop[0].toUpperCase() + prop.slice(1);
  let cur = c;
  const seen = new Set();
  while (cur && !seen.has(cur.name)) {
    seen.add(cur.name);
    if (cur.methods['get' + cap] || cur.methods['is' + cap] || cur.methods['set' + cap] || cur.methods[prop]) return true;
    const ext = (jcode[cur.file].match(/\bclass\s+\w+\s+extends\s+(\w+)/) || [])[1];
    cur = ext ? classes[ext] : null;
  }
  return false;
}
function checkJsp() {
  const returned = returnedOutcomes();
  jspFiles.forEach((f) => {
    const raw = rawOf(f);
    const t = raw.replace(/<%--[\s\S]*?--%>/g, (s) => s.replace(/[^\n]/g, ' ')).replace(/<!--[\s\S]*?-->/g, (s) => s.replace(/[^\n]/g, ' '));
    // includes and links
    let m;
    const ire = /<%@\s*include\s+file\s*=\s*"([^"]+)"/g;
    while ((m = ire.exec(t))) {
      const p = m[1].startsWith('/') ? 'web' + m[1] : path.posix.join(path.posix.dirname(f), m[1]);
      if (!exists(p)) err(f, lineAt(t, m.index), `include ${m[1]} not found`);
    }
    const jre = /<jsp:include\s+page\s*=\s*"([^"]+)"/g;
    while ((m = jre.exec(t))) {
      const p = m[1].startsWith('/') ? 'web' + m[1] : path.posix.join(path.posix.dirname(f), m[1]);
      if (!exists(p)) err(f, lineAt(t, m.index), `jsp:include ${m[1]} not found`);
    }
    const lre = /(?:href|action|src)\s*=\s*"([^"#?]+?)(?:\?[^"]*)?"/g;
    while ((m = lre.exec(t))) {
      const u = m[1];
      if (/^(https?:|mailto:|#|<%|\$\{|javascript:)/.test(u) || /#\{|\$\{|<%/.test(u)) continue;
      if (/\.faces$/.test(u)) {
        const p = u.replace(/^\//, '').replace(/\.faces$/, '.jsp');
        if (!exists('web/' + p) && !exists(path.posix.join(path.posix.dirname(f), p))) err(f, lineAt(t, m.index), `link ${u} has no page`);
      } else if (/\.(css|js|png|gif|jpg|jsp)$/.test(u) && !/^\//.test(u) && !/^\.\.\//.test(u)) {
        if (!exists(path.posix.join(path.posix.dirname(f), u)) && !exists('web/' + u)) err(f, lineAt(t, m.index), `resource ${u} not found`);
      } else if (/^\/.*\.(css|js)$/.test(u)) {
        if (!exists('web' + u.replace(/^\/[^/]*(?=\/css|\/js)/, ''))) { /* context path prefix unknown */ }
      }
    }
    // tag balance for h:, f: and jsp: elements with bodies
    const stack = [];
    const tre = /<(\/?)((?:h|f|jsp):[A-Za-z]+)\b((?:"[^"]*"|'[^']*'|[^>"'])*?)(\/?)>/g;
    const NOBODY = new Set(['h:inputText', 'h:inputSecret', 'h:inputHidden', 'h:outputText', 'h:commandButton', 'h:selectOneMenu', 'h:selectBooleanCheckbox', 'h:message', 'h:messages', 'f:selectItem', 'f:selectItems', 'f:param', 'f:convertDateTime', 'f:convertNumber', 'f:attribute', 'jsp:include', 'jsp:param', 'h:column', 'h:graphicImage']);
    while ((m = tre.exec(t))) {
      const tag = m[2];
      if (m[4] === '/') continue;
      if (m[1] === '/') {
        const top = stack.pop();
        if (!top || top.tag !== tag) { err(f, lineAt(t, m.index), `</${tag}> does not match ${top ? '<' + top.tag + '> from line ' + top.line : 'any open tag'}`); break; }
      } else {
        const hasClose = new RegExp('</' + tag.replace(':', '\\:') + '>').test(t.slice(tre.lastIndex));
        if (NOBODY.has(tag) && !hasClose) continue;
        stack.push({ tag, line: lineAt(t, m.index) });
      }
    }
    if (stack.length) err(f, stack[stack.length - 1].line, `<${stack[stack.length - 1].tag}> never closed`);
    // taglibs declared when used
    if (/<h:/.test(t) && !/prefix\s*=\s*"h"/.test(t) && !/includes\//.test(f)) err(f, 1, 'h: tags used without the html taglib');
    if (/<f:/.test(t) && !/prefix\s*=\s*"f"/.test(t) && !/includes\//.test(f)) err(f, 1, 'f: tags used without the core taglib');
    // EL
    const vars = new Set(['row', 'item', 'pageContext', 'param', 'facesContext', 'requestScope', 'sessionScope', 'applicationScope', 'initParam', 'cookie', 'header']);
    const vre = /\bvar\s*=\s*"(\w+)"/g;
    while ((m = vre.exec(t))) vars.add(m[1]);
    const ere = /[#$]\{([^}]*)\}/g;
    while ((m = ere.exec(t))) {
      const expr = m[1].trim();
      const head = (expr.match(/^([A-Za-z_]\w*)\s*(?:\.\s*([A-Za-z_]\w*))?/) || []);
      if (!head[1] || vars.has(head[1])) continue;
      if (/^(true|false|null|empty|not)$/.test(head[1])) continue;
      const b = beans[head[1]];
      if (!b) { err(f, lineAt(t, m.index), `#{${expr}}: no managed bean named ${head[1]}`); continue; }
      if (head[2] && !memberExists(b.cls, head[2])) err(f, lineAt(t, m.index), `#{${expr}}: ${b.cls} has no member ${head[2]}`);
    }
    // outcomes
    const are = /<h:command(?:Button|Link)\b[^>]*\baction\s*=\s*"([^"#$]+)"/g;
    while ((m = are.exec(t))) {
      if (!outcomes.has(m[1]) && !returned.has(m[1])) warn(f, lineAt(t, m.index), `action outcome "${m[1]}" is not in a navigation rule or returned by a web bean`);
    }
    // forms
    if (!/includes\//.test(f)) {
      const fre = /<h:form\b[\s\S]*?<\/h:form>/g;
      while ((m = fre.exec(t))) {
        if (!/token/i.test(m[0]) && !/^web\/(login)\.jsp$/.test(f)) warn(f, lineAt(t, m.index), 'h:form without a token field (duplicate-submission guard)');
      }
    }
    const REVIEWED = new Set(['documentBean.uploadHtml', 'reportBean.policyHtml', 'reportBean.claimHtml', 'reportBean.agingHtml', 'reportBean.opsHtml', 'adminBean.systemHtml']);
    const tagre = /<h:outputText\b[^>]*>/g;
    while ((m = tagre.exec(t))) {
      if (!/escape\s*=\s*"false"/.test(m[0])) continue;
      const v = (m[0].match(/value\s*=\s*"#\{(\w+\.\w+)\}"/) || [])[1];
      if (v && REVIEWED.has(v)) { reviewed.push(f + ': ' + v); } else err(f, lineAt(t, m.index), 'escape="false" on an output that is not in the reviewed list');
    }
    const sre = /<%[^@-][\s\S]*?%>/g;
    while ((m = sre.exec(t))) {
      if (/^<%\s*String\s+pageTitle\s*=\s*"[^"]*"\s*;\s*%>$/.test(m[0])) { titleScriptlets++; continue; }
      if (!/includes\//.test(f)) warn(f, lineAt(t, m.index), 'scriptlet other than the page-title constant');
    }
  });
}

// ------------------------------------------------------------------ config
function checkConfig() {
  walk('config', ['.example', '.properties']).forEach((f) => {
    rawOf(f).split(/\r?\n/).forEach((l, i) => {
      const m = l.match(/^\s*([\w.]*(?:password|passwd|pwd|secret|token)(?!\.iterations)[\w.]*)\s*=\s*(\S.*)$/i);
      if (m) err(f, i + 1, `config line has a value for a credential key (${m[1]})`);
    });
  });
  if (exists('config/pi.properties')) warn('config/pi.properties', 1, 'a local config file exists; it must not be shipped');
}

// ------------------------------------------------------------------ run
javaFiles.forEach((f) => { checkJavaRules(f); checkUses(f); checkSql(f); checkJavaMisc(f); });
checkServices();
checkTestRegistration();
checkXml();
checkJsp();
checkConfig();

const summary = {
  checkedAt: new Date().toISOString(),
  method: 'tools/static_check.js (heuristic; not a Java compiler)',
  javaFiles: javaFiles.length,
  classes: Object.keys(classes).length,
  jspFiles: jspFiles.length,
  xmlFiles: xmlFiles.length,
  managedBeans: Object.keys(beans).length,
  schemaTables: Object.keys(tables).length,
  reviewedUnescapedOutputs: reviewed,
  titleScriptlets,
  errors: errors.length,
  warnings: warnings.length,
  errorList: errors,
  warningList: warnings
};
const oi = process.argv.indexOf('--out');
if (oi > 0) fs.writeFileSync(path.resolve(process.argv[oi + 1]), JSON.stringify(summary, null, 2) + '\n', 'utf8');
errors.slice(0, 300).forEach((e) => console.log('ERROR ' + e));
warnings.slice(0, 120).forEach((w) => console.log('WARN  ' + w));
if (errors.length > 300) console.log(`... ${errors.length - 300} more errors`);
if (warnings.length > 120) console.log(`... ${warnings.length - 120} more warnings`);
console.log(`\nstatic check: ${javaFiles.length} .java, ${jspFiles.length} .jsp/.jspf, ${xmlFiles.length} .xml, ${summary.managedBeans} managed beans, ${summary.schemaTables} tables: ${errors.length} error(s), ${warnings.length} warning(s)`);
process.exit(errors.length ? 1 : 0);
