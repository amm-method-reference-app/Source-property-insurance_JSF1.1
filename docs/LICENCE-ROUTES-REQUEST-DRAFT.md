# Draft: request for licence routes (template, NOT SENT)

This is a draft for you to complete and send yourself, if you want one. Nothing was sent. Fill in every `<placeholder>`.

---

To: `<licensing or software-asset contact in your organisation>`
Subject: Licence route for archived Java web software, isolated training use

Hello `<name>`,

I would like to run a synthetic training application (no real customer data, loopback only, not connected to any production system)
that needs the following archived software. Could you confirm whether we may download and use each item, and under which licence?

| Item | Version | Download source to be used | Licence I expect | Question |
| --- | --- | --- | --- | --- |
| Java 2 SDK, Standard Edition | 1.4.2_`<update>` | Oracle Java Archive | Oracle Binary Code Licence of the time | Is archive use for internal training allowed under our agreement? |
| Apache Tomcat | 5.5.`<x>` | archive.apache.org | Apache License 2.0 | Any internal policy on end-of-life software? |
| JavaServer Faces reference implementation | 1.1_`<0x>` | `<archive location>` | `<licence printed in the download>` | Which licence text applies to that archived binary? |
| Apache Commons (BeanUtils, Collections, Digester, Logging), JSTL 1.1 | as shipped with the JSF RI | the same archive | Apache License 2.0 | none |
| PostgreSQL server and JDBC driver | 8.0.`<x>` / 8.0-`<build>` JDBC 3 | postgresql.org archive | PostgreSQL Licence / BSD-2 | Any internal policy on end-of-life software? |
| Apache Ant | 1.6.`<x>` | archive.apache.org | Apache License 2.0 | none |

Intended use: `<team>`, `<number>` workstations, until `<date>`, inside `<an isolated virtual machine with no inbound network access>`.

Thank you,
`<your name>`

---
