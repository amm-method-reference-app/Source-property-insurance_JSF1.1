# Bring-up guide

**Status: Not run.** Nothing below has been executed. The commands are written from the tools' documented behaviour and
have never been tried against this source. When a step fails, send back the first error message (see "What to send back").

Everything is synthetic and for a local, non-production machine. Every service binds to loopback. No step needs a real credential
from anyone else: you choose the database and demo passwords yourself and keep them in your local, git-ignored config files.

## 0. What you need (see `DEPENDENCIES.md` for sources and licences)

| Need | Historical profile | Notes |
| --- | --- | --- |
| JDK | 1.4.2 | `-source 1.4 -target 1.4`. A modern JDK refuses these flags (see "Modern host" below). |
| Ant | 1.6.x or later | build and war |
| Tomcat | 5.5.x | Servlet 2.4 / JSP 2.0 |
| JSF RI | 1.1 | jars in `lib/` |
| PostgreSQL | 8.0.x, plus JDBC 3 driver | server on loopback port 5432 |

Unpack every download into a new empty folder first. Copy only the jars named in `lib/README.txt` into `lib/`.

## 1. Create the database

```powershell
powershell -File scripts\create-demo-db.ps1
```

psql asks for the new role's password; choose one and remember it. The script refuses any database name other than `pi_demo` or one ending `_test`.

## 2. Configure

```powershell
Copy-Item config\pi.properties.example config\pi.properties
```

Edit `config\pi.properties`: set `db.password` to the role password and `seed.demoPassword` to a password of at least 10 characters (this one
becomes every demo user's password, so use something you do not use anywhere else). Set `storage.docDir` to an existing local folder.
The file is listed in `.gitignore`.

## 3. Build

```powershell
ant compile
```

Expected if everything is right: `BUILD SUCCESSFUL`. This has never happened. Expect some first-compile errors; the static check
(`docs/STATUS.md`) is heuristic and is not a compiler.

## 4. Load demo data

```powershell
powershell -File scripts\seed.ps1 -Action load
```

Type `LOAD DEMO DATA` when asked. The tool refuses if `customer` already holds rows, if the URL is not loopback, or if the database name is not a demo name.

## 5. Run the tests (optional but recommended before the web app)

```powershell
powershell -File scripts\run-tests.ps1 -CoreOnly
```

Runs only the checks that need no database (including the PBKDF2 test vectors). For the database tests, copy
`config\pi.test.properties.example` to `config\pi.test.properties`, create a database whose name ends in `_test` with
`scripts\create-demo-db.ps1 -Database pi_demo_test`, seed it, then run `scripts\run-tests.ps1` without `-CoreOnly`.

## 6. Build and deploy the web app

```powershell
ant war
```

Copy `dist\pi.war` to Tomcat's `webapps` folder. Start Tomcat with the system property `-Dpi.config=<full path to config\pi.properties>`
(set it in `CATALINA_OPTS` for your shell session; do not put the password in the war). Bind the HTTP connector to 127.0.0.1 in Tomcat's
`conf\server.xml` (`address="127.0.0.1"`), then browse to `http://127.0.0.1:8080/pi/`.

Log in as one of the seeded users (see `OPERATIONS.md`) with the seed demo password you set.

## 7. Run a batch job

```powershell
java -Dpi.config=config\pi.properties -cp "build\classes;lib\*" demo.pi.job.JobMain job RENEWAL
```

(`lib\*` wildcards need a newer JVM; on 1.4.2, list the jars one by one, as `scripts\run-tests.ps1` does.)

## Modern host (not the historical profile)

A current JDK cannot target 1.4. Options, none of them tried: (a) install a JDK 8 and change `source`/`target` in `build.xml` to 1.5
(the source does not use any 1.5 feature, so it also compiles at that level), use Tomcat 5.5 or 6, and report that as a deviation;
(b) keep 1.4.2 inside an isolated virtual machine with no inbound network access. Whichever you choose, say so when reporting results;
neither has been tested here.

## What to send back

The first error you see, copied exactly, with the step number (3 is the likeliest). Compile errors are the most valuable thing you can send:
the source has been checked only with heuristic scripts that are not a compiler.
