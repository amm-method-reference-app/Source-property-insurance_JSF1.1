# Dependency inventory

No third-party binary is shipped in this project. Download each item yourself from the official archive, unpack it in a **new empty
folder** (downloaded files are untrusted data), check the licence text that comes with it, and copy only the jars you need into `lib/`.

Status column: **Not run** means the item has never been downloaded, compiled against or executed during this build.

| Item | Intended version | Used for | Where it comes from | Licence (to confirm on download) | Status |
| --- | --- | --- | --- | --- | --- |
| Java 2 SDK, Standard Edition | 1.4.2 (source and target 1.4) | compile and run | Oracle Java Archive | Oracle binary licence of the time | Not run |
| Apache Ant | 1.6.x | `build.xml` | archive.apache.org | Apache 2.0 | Not run |
| Apache Tomcat | 5.5.x (Servlet 2.4, JSP 2.0) | web container | archive.apache.org | Apache 2.0 | Not run |
| JSF reference implementation | 1.1 (`jsf-api.jar`, `jsf-impl.jar`) | `javax.faces`, JSP tag library | archive of the JSF RI 1.1 | confirm on download | Not run |
| Commons BeanUtils, Collections, Digester, Logging | the versions in the RI's `lib` folder | needed by the JSF RI | with the RI | Apache 2.0 | Not run |
| JSTL | 1.1 (`jstl.jar`, `standard.jar`) | needed by the JSF RI | with the RI or Jakarta Taglibs archive | Apache 2.0 | Not run |
| PostgreSQL server | 8.0.x | datastore | postgresql.org archive | PostgreSQL licence | Not run |
| PostgreSQL JDBC driver | JDBC 3 build matching 8.0 | `db.driver=org.postgresql.Driver` | jdbc.postgresql.org archive | BSD-2 | Not run |
| `servlet-api.jar`, `jsp-api.jar` | from Tomcat 5.5 | compile only; excluded from the war | Tomcat's `common/lib` | Apache 2.0 | Not run |

Tools used only for the checks that were actually run in this session: Node.js v24.18.0 (`tools/*.js`) and Windows PowerShell 5.1.
`tools/` uses only Node built-in modules.

Modern-host note: a current JDK cannot compile with `-source 1.4`. See `docs/BRING-UP.md` for the options and `docs/ARCHITECTURE.md`
(Deviations) for what the project does and does not claim.

Not verified: the exact jar names and build numbers of the 2005-era files; see `docs/RESEARCH-NOTE.md`.
