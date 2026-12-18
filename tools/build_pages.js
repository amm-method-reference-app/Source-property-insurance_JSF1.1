#!/usr/bin/env node
// Builds docs/project-summary.html and docs/token-usage-and-time.html from recorded data only:
//   docs/loc-measurement.json   (tools/count_loc.js --out)
//   docs/static-check.json      (tools/static_check.js --out)
//   docs/execution-record.json  (hand-copied results of the commands that really ran)
//   docs/usage-record.json      (hand-copied telemetry; null means unavailable), and file times on disk.
// Anything not recorded is printed as "unavailable". No estimates.
'use strict';
const fs = require('fs');
const path = require('path');
const ROOT = path.resolve(__dirname, '..');
const readJson = (rel) => JSON.parse(fs.readFileSync(path.join(ROOT, rel), 'utf8').replace(/^﻿/, ''));
const loc = readJson('docs/loc-measurement.json');
const usage = readJson('docs/usage-record.json');
const sc = readJson('docs/static-check.json');
const exec = readJson('docs/execution-record.json');
const fmt = (n) => Number(n).toLocaleString('en-US');
const esc = (s) => String(s).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;');
const t = loc.totals;
const get = (k) => t[k] || { files: 0, physical: 0, code: 0 };
const unavail = '<span class="bad">unavailable</span>';
const nv = (v) => (v === null || v === undefined ? unavail : fmt(v));

const baseCss = `body{font-family:Arial,Helvetica,sans-serif;background:#e6e6e6;margin:0;padding:24px;color:#222}
.wrap{max-width:1000px;margin:0 auto}h1{margin:0 0 4px}h2{margin:0 0 10px;font-size:18px}
.card{background:#fff;border-radius:6px;padding:18px 22px;margin:16px 0;box-shadow:0 1px 3px rgba(0,0,0,.15)}
table{border-collapse:collapse;width:100%;font-size:14px}th,td{text-align:left;padding:6px 8px;border-bottom:1px solid #ddd}
th{background:#f3f3f3}td.n,th.n{text-align:right}.warn{background:#fff4d6;border-left:4px solid #c88a00;padding:10px 14px}
.bad{color:#a00;font-weight:bold}.muted{color:#666;font-size:13px}code{background:#f0f0f0;padding:1px 4px}
.cards{display:flex;flex-wrap:wrap;gap:12px}.stat{flex:1 1 200px;background:#f7f7f7;border-radius:6px;padding:12px 14px}
.stat b{display:block;font-size:22px}`;

function page(title, body, bar) {
  return `<!DOCTYPE html>\n<html lang="en">\n<head>\n<meta charset="utf-8">\n<title>${esc(title)}</title>\n<style>${baseCss}\n.bar{background:${bar};color:#fff;padding:14px 22px;border-radius:6px}.bar h1{margin:0;font-size:24px}.bar .muted{color:#eee}a{color:#1b4f8a}</style>\n</head>\n<body>\n<div class="wrap">\n${body}\n</div>\n</body>\n</html>\n`;
}
const trow = (cells, cls) => '<tr>' + cells.map((c, i) => `<td${cls && cls[i] ? ` class="${cls[i]}"` : ''}>${c}</td>`).join('') + '</tr>';

// ---------------------------------------------------------------- project summary
const appPlusTest = t.source.code;
const range = loc.range;
const where = appPlusTest >= range.low && appPlusTest <= range.high ? 'inside' : (appPlusTest < range.low ? 'below' : 'above');
const sizeRows = ['app', 'test', 'source', 'pages', 'markup', 'css', 'sql', 'config', 'tooling']
  .map((k) => trow([esc(k), fmt(get(k).files), fmt(get(k).physical), fmt(get(k).code)], ['', 'n', 'n', 'n'])).join('\n');
const top = loc.files.filter((f) => ['app', 'test', 'pages'].includes(f.kind)).sort((a, b) => b.code - a.code).slice(0, 10)
  .map((f) => trow([esc(f.file), esc(f.kind), fmt(f.code)], ['', '', 'n'])).join('\n');
const execRows = exec.runs.map((r) => trow([`<code>${esc(r.command)}</code>`, esc(r.result)])).join('\n');
const slices = exec.features || [];

const summary = page('Project summary: property insurance on JSF 1.1', `
<div class="bar"><h1>Property insurance on JavaServer Faces 1.1 (Tomcat 5.5, PostgreSQL 8.0)</h1>
<div class="muted">Measured ${esc(loc.measuredAt)} by <code>${esc(loc.method)}</code></div></div>
<div class="card warn"><b>Status: source-complete, not run.</b> Nothing was compiled, nothing was deployed to Tomcat, nothing ran against PostgreSQL, and no test has run.
There is no JDK, Tomcat or PostgreSQL on the build machine. No application feature is "verified by execution".</div>

<div class="card"><h2>At a glance</h2><div class="cards">
<div class="stat"><b>${fmt(appPlusTest)}</b>source code lines (app plus test), ${where} the ${fmt(range.low)}-${fmt(range.high)} reference range</div>
<div class="stat"><b>${fmt(get('app').files + get('test').files)}</b>Java files</div>
<div class="stat"><b>${fmt(get('pages').files)}</b>JSP view files</div>
<div class="stat"><b>${fmt(sc.schemaTables)}</b>database tables</div>
<div class="stat"><b>${fmt(sc.errors)} / ${fmt(sc.warnings)}</b>static-check errors / warnings</div>
<div class="stat"><b>${fmt(loc.testBegins)}</b>test sections declared (none run)</div></div></div>

<div class="card"><h2>Technology stack</h2>
<table><tr><th>Layer</th><th>Choice</th><th>Status</th></tr>
<tr><td>View</td><td>JavaServer Faces 1.1 on JSP 2.0 (JSF 1.1 reference implementation)</td><td>Not run</td></tr>
<tr><td>Container</td><td>Apache Tomcat 5.5 (Servlet 2.4, JSP 2.0)</td><td>Not run</td></tr>
<tr><td>Language</td><td>Java source at 1.4 level (<code>-source 1.4 -target 1.4</code>)</td><td>Not compiled</td></tr>
<tr><td>Database</td><td>PostgreSQL 8.0 over JDBC</td><td>Not run</td></tr>
<tr><td>Build</td><td>Apache Ant (<code>build.xml</code>)</td><td>Not run</td></tr>
<tr><td>Local tooling</td><td>Node.js scripts for line count, static check and these pages</td><td>Verified by execution (see below)</td></tr></table></div>

<div class="card"><h2>Source size and largest files</h2>
<table><tr><th>Kind</th><th class="n">Files</th><th class="n">Physical lines</th><th class="n">Code lines</th></tr>${sizeRows}</table>
<p class="muted">"Code" excludes blank and comment-only lines. Source is app plus test Java: ${fmt(appPlusTest)} lines, which is ${where} the reference range
(${fmt(range.low)} to ${fmt(range.high)}). Pages, XML, CSS, SQL, config and tooling are reported separately and are not added to that total. Nothing was padded or trimmed to reach a number.</p>
<table><tr><th>File</th><th>Kind</th><th class="n">Code lines</th></tr>${top}</table></div>

<div class="card"><h2>Architecture</h2>
<p>Browser, then Tomcat running the JSF servlet. Page beans in <code>demo.pi.web</code> hold presentation state only. They call static service classes in
<code>demo.pi.service</code>, which check permissions at the service boundary (<code>Authz.require</code>), run each operation in one JDBC transaction (<code>Tx</code>) and write the audit row in the same transaction.
Batch jobs (<code>demo.pi.job</code>) and the seed tool (<code>demo.pi.seed</code>) call the same services. Money is whole cents; time comes only from <code>Clock</code>.
A connection is opened per transaction, without a pool, which is a training simplification.</p></div>

<div class="card"><h2>Implemented surface and limitations</h2>
<p>Written as source: login with lockout and idle expiry, customers and properties, rating, quote, bind, endorse, cancel, reinstate, renew, underwriting referrals and moratoria,
claims with reserves, payments, recoveries and fraud review, invoices, payments, refunds, payment plans, commissions, reinsurance treaties and cessions, document upload with hash check,
letters, tasks, reports with CSV, user, lookup and audit administration, five batch jobs and a guarded seed and reset tool. Each is <b>Not run</b>.</p>
<ul>${(exec.limitations || []).map((l) => `<li>${esc(l)}</li>`).join('')}</ul></div>

<div class="card"><h2>Verification status</h2>
<table><tr><th>State</th><th>What is in it</th></tr>
<tr><td>Verified by execution</td><td>Only the local Node commands listed below. Nothing in the Java, JSP, XML or SQL.</td></tr>
<tr><td>Statically checked</td><td>${fmt(sc.javaFiles)} Java files, ${fmt(sc.jspFiles)} JSP files, ${fmt(sc.xmlFiles)} XML files and ${fmt(sc.schemaTables)} tables by <code>tools/static_check.js</code>:
${fmt(sc.errors)} errors, ${fmt(sc.warnings)} warnings. A heuristic cross-reference, not a Java compiler, not a JSP engine and not a PostgreSQL parser.</td></tr>
<tr><td><b>Not run</b></td><td>Compilation, every application feature, all ${fmt(loc.testBegins)} declared test sections, the seed, the batch jobs and the Ant build. Nothing was executed.</td></tr></table>
<h2 style="margin-top:16px">Commands that really ran</h2>
<table><tr><th>Command</th><th>Result</th></tr>${execRows}</table>
<p class="muted">${esc(exec.note)}</p></div>

<div class="card"><h2>Documents</h2><ul>
<li><a href="../README.md">README.md</a></li>
<li><a href="STATUS.md">STATUS.md</a></li>
<li><a href="BRING-UP.md">BRING-UP.md</a></li>
<li><a href="STATIC-CHECK.md">STATIC-CHECK.md</a></li>
<li><a href="TEST-ACCEPTANCE.md">TEST-ACCEPTANCE.md</a></li>
<li><a href="OPERATIONS.md">OPERATIONS.md</a></li>
<li><a href="ARCHITECTURE.md">ARCHITECTURE.md</a></li>
<li><a href="CONTRACT.md">CONTRACT.md</a></li>
<li><a href="RESEARCH-NOTE.md">RESEARCH-NOTE.md</a></li>
<li><a href="LICENCE-ROUTES-REQUEST-DRAFT.md">LICENCE-ROUTES-REQUEST-DRAFT.md</a> (template, not sent)</li>
<li><a href="token-usage-and-time.html">token-usage-and-time.html</a></li></ul></div>`, '#1b4f8a');

// ---------------------------------------------------------------- token usage and time
const files = [];
(function walk(d) {
  fs.readdirSync(d, { withFileTypes: true }).forEach((e) => {
    const p = path.join(d, e.name);
    if (e.isDirectory()) { if (e.name !== 'node_modules') walk(p); } else files.push(fs.statSync(p));
  });
})(ROOT);
const first = new Date(Math.min(...files.map((s) => s.birthtimeMs))).toISOString();
const lastM = new Date(Math.max(...files.map((s) => s.mtimeMs))).toISOString();
const tk = usage.tokens || {};
const sumTokens = (tk.input === null || tk.input === undefined || tk.output === null || tk.output === undefined) ? null : tk.input + tk.output;
const byModel = usage.byModel || [];
const byPhase = usage.byPhase || [];
const timeline = usage.timeline || [];

const tokens = page('Token usage and time', `
<div class="bar"><h1>Token usage and time</h1>
<div class="muted">Built from <code>docs/usage-record.json</code> and file timestamps by <code>tools/build_pages.js</code></div></div>
<div class="card warn"><b>Read this first.</b> ${esc(usage.caveat)}</div>

<div class="card"><h2>Summary cards</h2><div class="cards">
<div class="stat"><b>${nv(tk.input)}</b>input tokens</div>
<div class="stat"><b>${nv(tk.output)}</b>output tokens</div>
<div class="stat"><b>${sumTokens === null ? unavail : fmt(sumTokens)}</b>input plus output</div>
<div class="stat"><b>${nv(usage.subagentCount)}</b>subagents launched</div>
<div class="stat"><b>${esc(first.slice(0, 10))}</b>first file created on disk</div>
<div class="stat"><b>${esc(lastM.slice(0, 10))}</b>last file changed on disk</div></div></div>

<div class="card"><h2>Tokens by type</h2>
<table><tr><th>Type</th><th class="n">Tokens</th></tr>
<tr><td>Input</td><td class="n">${nv(tk.input)}</td></tr>
<tr><td>Output</td><td class="n">${nv(tk.output)}</td></tr>
<tr><td>Cache read</td><td class="n">${nv(tk.cacheRead)}</td></tr>
<tr><td>Cache creation</td><td class="n">${nv(tk.cacheCreation)}</td></tr></table>
<p class="muted">Source: ${esc(usage.source)}.</p></div>

<div class="card"><h2>By model</h2>
${byModel.length ? `<table><tr><th>Model</th><th class="n">Input</th><th class="n">Output</th></tr>${byModel.map((m) => trow([esc(m.model), nv(m.input), nv(m.output)], ['', 'n', 'n'])).join('')}</table>` : `<p>${unavail}: no per-model breakdown was available to this session.</p>`}</div>

<div class="card"><h2>By phase</h2>
${byPhase.length ? `<table><tr><th>Phase</th><th class="n">Tokens</th><th class="n">Wall-clock</th></tr>${byPhase.map((p) => trow([esc(p.phase), nv(p.tokens), p.wallClock ? esc(p.wallClock) : unavail], ['', 'n', 'n'])).join('')}</table>` : `<p>${unavail}: per-phase token counts and timings were not recorded.</p>`}</div>

<div class="card"><h2>Timeline</h2>
<table><tr><th>Measure</th><th class="n">Value</th></tr>
<tr><td>Earliest project file creation time on disk</td><td class="n">${esc(first)}</td></tr>
<tr><td>Latest project file modification time on disk (before this page was written)</td><td class="n">${esc(lastM)}</td></tr>
<tr><td>Files counted for those timestamps</td><td class="n">${fmt(files.length)}</td></tr></table>
${timeline.length ? `<table style="margin-top:10px"><tr><th>When</th><th>Event</th></tr>${timeline.map((e) => trow([esc(e.at), esc(e.event)])).join('')}</table>` : ''}
<p class="muted">File times show when files existed on disk. They are not effort or compute time, and they include idle waiting and the summarising of the conversation.</p></div>

<div class="card"><h2>What this does not show</h2>
<ul>${(usage.notShown || []).map((l) => `<li>${esc(l)}</li>`).join('')}</ul></div>

<div class="card"><h2>How these numbers were produced</h2>
<p>Token counts come from the session usage record that was copied by hand into <code>docs/usage-record.json</code> (null means the figure was not available). Dates come from
file system timestamps read by <code>tools/build_pages.js</code>. Code size for scale: application ${fmt(get('app').code)}, test ${fmt(get('test').code)}, SQL ${fmt(get('sql').code)} code lines
from <code>tools/count_loc.js</code>. No tokens-per-line figure is given, because it would mix measured and unmeasured data. No figure on this page is estimated.</p></div>
<p><a href="project-summary.html">Back to project summary</a></p>`, '#6a3d9a');

fs.writeFileSync(path.join(ROOT, 'docs/project-summary.html'), summary, 'utf8');
fs.writeFileSync(path.join(ROOT, 'docs/token-usage-and-time.html'), tokens, 'utf8');
console.log('wrote docs/project-summary.html and docs/token-usage-and-time.html');
