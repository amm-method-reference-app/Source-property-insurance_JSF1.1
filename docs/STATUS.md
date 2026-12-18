# Status

**Source-complete, not run.** Read this before trusting anything in the project.

## Three states
| State | Meaning here | What is in it |
| --- | --- | --- |
| Verified by execution | A recorded command and its result | Only the local Node.js tools: `static_check.js`, `count_loc.js`, `build_pages.js`, `check_html.js` (see `docs/execution-record.json`) |
| Statically checked | A named script read the files | Cross-references between Java, JSP, XML and SQL, as listed and limited in `STATIC-CHECK.md` |
| **Not run** | Written, never executed | Compilation, the Ant build, every Java class, every JSP, Tomcat deployment, the schema on PostgreSQL 8.0, the seed, all 50 declared test sections, the five batch jobs, manual acceptance |

## Environment probe (2026-12-17)
Found: Node.js v24.18.0. Not found: Java (JDK or JRE), Ant, Tomcat, PostgreSQL, Docker, git. Nothing else was probed for virtualization. The user chose JSF 1.1 + Tomcat 5.5 and PostgreSQL 8.0 after the blocker was clear, so no substitute stack was built.

## Measured size
From `docs/loc-measurement.json` (script `tools/count_loc.js`). The README and both HTML pages quote the same figures.
Java application 9,464 + tests 3,219 = **12,683 code lines**, against a reference range of 8,500-11,500: **1,183 above the top of the range**. Pages 2,029, XML 303, CSS 88, SQL 401, config 30; these are not added to the Java total.

## Static check
0 errors and 11 warnings after the final edit, and the checker itself was changed during the build (listed in `STATIC-CHECK.md`, several changes narrow what it reports). The clean result is weaker than it sounds.

## Known gaps and risks
- The first compile will probably fail somewhere. Every Java file is unseen by a compiler.
- JSF 1.1 specifics written from memory and unverified: the hidden-token round trip on postback, `h:commandLink` with `f:param` in `h:dataTable`, EL operators, the DOCTYPE in `header.jspf`, the JDBC driver file name for the era.
- Not verified from sources: the J2EE 1.4 date and the JSF RI patch level (see `RESEARCH-NOTE.md`).
- Web search was unavailable, so the research used direct page fetches.
- Limitations of the design: no connection pool; PBKDF2 uses HMAC-SHA1; `must_change` is stored, not enforced; hand-written multipart parser; no version column (last write wins outside the locked money paths); no TLS.
- No seed has run, so no row counts exist. The seed's targets (at least 100 customers, 150 policies, 500 related records, 10 users) are targets, not results.
- The token and time page shows token figures as unavailable; none were available to the assistant.

## Next step
Follow `BRING-UP.md` and send back the first real compile error or stack trace.