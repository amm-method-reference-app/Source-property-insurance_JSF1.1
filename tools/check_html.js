#!/usr/bin/env node
// Checks the two generated HTML pages: balanced tags, the required section headings, and relative links that resolve.
'use strict';
const fs = require('fs');
const path = require('path');
const ROOT = path.resolve(__dirname, '..');
const VOID = new Set(['meta', 'br', 'hr', 'img', 'input', 'link']);
const SECTIONS = {
  'docs/project-summary.html': ['At a glance', 'Technology stack', 'Source size and largest files', 'Architecture', 'Implemented surface and limitations', 'Verification status'],
  'docs/token-usage-and-time.html': ['Summary cards', 'Tokens by type', 'By model', 'By phase', 'Timeline', 'What this does not show', 'How these numbers were produced']
};
let problems = 0;
Object.keys(SECTIONS).forEach((rel) => {
  const file = path.join(ROOT, rel);
  if (!fs.existsSync(file)) { console.log(`FAIL ${rel}: missing`); problems++; return; }
  const html = fs.readFileSync(file, 'utf8').replace(/<style>[\s\S]*?<\/style>/g, '');
  const stack = [];
  const re = /<(\/?)([a-zA-Z][a-zA-Z0-9]*)\b[^>]*?(\/?)>/g;
  let m;
  while ((m = re.exec(html))) {
    const [, close, tag0, self] = m;
    const tag = tag0.toLowerCase();
    if (VOID.has(tag) || self) continue;
    if (!close) stack.push(tag);
    else if (stack.pop() !== tag) { console.log(`FAIL ${rel}: unbalanced </${tag}> near index ${m.index}`); problems++; break; }
  }
  if (stack.length) { console.log(`FAIL ${rel}: unclosed ${stack.join(',')}`); problems++; }
  let at = -1;
  SECTIONS[rel].forEach((h) => {
    const i = html.indexOf(`<h2>${h}</h2>`);
    if (i < 0) { console.log(`FAIL ${rel}: missing section "${h}"`); problems++; }
    else if (i < at) { console.log(`FAIL ${rel}: section "${h}" is out of order`); problems++; }
    else at = i;
  });
  const hre = /href="([^"]+)"/g;
  let h;
  let n = 0;
  while ((h = hre.exec(html))) {
    const href = h[1];
    n++;
    if (/^(https?:|#|mailto:)/.test(href)) continue;
    if (!fs.existsSync(path.resolve(path.dirname(file), decodeURI(href.split('#')[0])))) { console.log(`FAIL ${rel}: broken link ${href}`); problems++; }
  }
  console.log(`checked ${rel}: ${n} links`);
});
console.log(problems ? `${problems} problem(s)` : 'html ok: tags balanced, sections present and in order, relative links resolve');
process.exit(problems ? 1 : 0);
