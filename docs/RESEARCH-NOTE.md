# Research note: JavaServer Faces 1.x, 2000-2005

**How this research was done.** The web-search tool was unavailable in this session: three queries were tried and each was refused by the
model gateway with an HTTP 400 error. Instead, known pages were fetched directly. The fetch tool returns a summary written by a small
model, not the raw page, so every fact below is only as good as that summary. No user code, credentials or personal details were sent.

## Facts taken from fetched pages

| Fact | Source page (fetched 2026-12-17) | Which release the page covers |
| --- | --- | --- |
| JSF 1.0 final 2004-03-11; JSF 1.1 2004-05-27, a bug-fix release with no specification changes; JSF 1.2 2006-05-11 (Java EE 5) | Wikipedia, "Jakarta Server Faces" | All releases (history table) |
| JSF 1.x used JSP as its default view technology (Facelets became the default in 2.0) | Wikipedia, "Jakarta Server Faces" | All releases |
| The reference implementation was later named Mojarra; infobox initial release 2004-03-03; the 1.x API package is `javax.faces` | Wikipedia, "Eclipse Mojarra" | All releases. The page does not name the `com.sun.faces` implementation package. |
| Tomcat 5.5.x implements Servlet 2.4 and JSP 2.0 and needs Java 1.4 or later (5.5 with a compatibility package); Tomcat 4.1 is Servlet 2.3 / JSP 1.2 / Java 1.3+ | tomcat.apache.org/whichversion.html | Current page for all lines; its newest entries are 11.0.30, 10.1.63 and 9.0.125, so it is not a 5.5 document |
| Tomcat 5.5.12 dated 2005-09-23 is the earliest 5.5 directory in the archive listing | archive.apache.org/dist/tomcat/tomcat-5/ | Archive listing |
| PostgreSQL 8.0.0 released 2005-01-19: native Windows server (2000 SP4, XP, 2003), savepoints, point-in-time recovery, tablespaces; the JDBC interface was removed from the core distribution | postgresql.org release notes 8.0.0 | 8.0 |
| `DROP TABLE IF EXISTS` arrived in 8.2 | postgresql.org release notes 8.2 | 8.2 |
| The last 8.0 point release is 8.0.26 | postgresql.org release notes index | All releases |
| J2SE 1.4 released February 2002 (the page gives both 6 and 13 February) with the `assert` keyword; J2SE 5.0 (2004-09-30) added generics, annotations, enums, autoboxing, varargs and the enhanced for loop | Wikipedia, "Java version history" | All releases |

## Not verified (no page confirmed it)

- The exact JSF 1.1 RI patch level of the era (1.1_01 or 1.1_02) and the exact list of jars in its `lib` folder (the list in `lib/README.txt`
  comes from general knowledge of the RI, not from a fetched page).
- The file name and build number of an 8.0-era PostgreSQL JDBC driver: the current download page lists only 42.x drivers.
- The J2EE 1.4 release date.
- Whether `ps.setMaxRows`, `setTimestamp(int, Timestamp, Calendar)` and `ResultSetMetaData.getColumnName` behave in the 8.0-era driver as
  the code assumes. These are JDBC 3 methods; the driver's support for them was not checked.
- Whether `h:dataTable` with `java.util.Map` rows and `#{row['key']}` behaves as expected in the 1.1 RI. This is standard JSF EL, but it was not run.

## Choices made from the research

| Choice | Reason |
| --- | --- |
| JSF 1.1 RI, not 1.2 | 1.2 is 2006 and needs Servlet 2.5 / JSP 2.1, outside 2000-2005 |
| JSP 2.0 views with `#{}` only inside JSF component attributes | JSF 1.1 on JSP 2.0 has two separate expression languages; the unified EL came with JSP 2.1 |
| Tomcat 5.5 (Servlet 2.4, JSP 2.0) | Matches JSF 1.1's needs and has archived 2005 releases |
| Java source at 1.4 level | J2SE 5.0 was only months old in 2005; Tomcat 5.5 still supported 1.4 |
| PostgreSQL 8.0 | The first native Windows release, 2005, so the bring-up works on Windows and Linux |
| Explicit sequences and no `IF EXISTS` in SQL | `IF EXISTS` is 8.2 |
| PBKDF2-HMAC-SHA1 written with `javax.crypto.Mac` | JDK 1.4 includes JCE with HmacSHA1; the `PBKDF2WithHmacSHA1` SecretKeyFactory name is not in 1.4, so the algorithm is written by hand and checked against RFC 6070 vectors (vectors verified with Node only) |
| Ant build | Ant was the standard Java build tool of the era |

## Licensing and support

All products here are long out of support. JSF RI, Tomcat and the PostgreSQL JDBC driver were distributed under open licences
(the JSF 1.1 RI under Sun's licence of the time, later CDDL/GPL with Classpath exception for Mojarra; Tomcat under Apache 2.0;
PostgreSQL under the PostgreSQL licence). The exact licence text of each archived binary must be read when it is downloaded;
see `LICENCE-ROUTES-REQUEST-DRAFT.md`. A J2SE 1.4.2 JDK is only available from Oracle's archive under its own licence terms.
Running unsupported software is acceptable here only because this is an isolated, loopback-only training system with synthetic data.
