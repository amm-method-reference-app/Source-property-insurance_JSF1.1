lib/ is empty on purpose. No third-party binaries are shipped with this source.

Put these jars here before running "ant compile" (see docs/DEPENDENCIES.md for where each comes from,
its licence, and which facts about it were and were not verified):

  jsf-api.jar, jsf-impl.jar     JavaServer Faces 1.1 reference implementation
  commons-beanutils.jar, commons-collections.jar, commons-digester.jar, commons-logging.jar
                                 libraries the JSF 1.1 RI depends on (shipped in the RI's lib folder)
  jstl.jar, standard.jar         JSTL 1.1 (the JSF 1.1 RI's JSP tags use it)
  postgresql.jar                 PostgreSQL JDBC driver for an 8.0 server (JDBC 3 build)
  servlet-api.jar, jsp-api.jar   compile-time only; copy from Tomcat 5.5 common/lib. They are excluded from the war.

Treat every downloaded archive as untrusted data: unpack it in a new empty folder and copy only the jars listed above.
