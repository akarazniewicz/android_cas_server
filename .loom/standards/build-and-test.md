## Build and test

### Maven is the only build tool
The project builds with Maven (`pom.xml`, packaging `war`). The `.gradle/` and `build/` directories
on disk are untracked leftovers (both are in `.gitignore`) — never add Gradle files or run Gradle
tasks, because nothing in the repo wires them to the CAS overlay.
Evidence: pom.xml, .gitignore (`build/`, `.gradle/`).

### Compile
`mvn -o -q -DskipTests compile` — verified offline in ~2 s once `~/.m2` holds the CAS 7.2.1
artifacts. Drop `-o` on a fresh machine: CAS transitive dependencies resolve from the
`shibboleth` and `pac4j` repositories declared in the pom, not only Maven Central.
Evidence: pom.xml `<repositories>`; verified run during discovery.

### Package
`mvn package` produces `target/android-cas-server-1.0.0.war`. The `maven-war-plugin` overlays the
upstream `cas-server-webapp-tomcat` WAR first, then this project's resources (project files win),
and `spring-boot-maven-plugin` repackages it as an executable WAR with main class
`org.apereo.cas.web.CasWebApplication`.
Evidence: pom.xml (`<overlays>`, `repackage`, `<mainClass>`); target/ contains `.war` and `.war.original`.

### Run locally
`java -jar target/android-cas-server-1.0.0.war` — serves on port 9000 over plain HTTP
(`server.port: 9000`, `server.ssl.enabled: false`). The server's advertised name is
`http://10.0.2.2:9000` (the Android emulator's alias for the host), so browser/curl clients on the
host must map `10.0.2.2:9000` to `localhost:9000`.
Evidence: src/main/resources/application.yml, pom.xml `<mainClass>`.

### Smoke test the OIDC flow end-to-end
With the server running: `./smoke-cas-flow.sh` (HTTP callback) and
`MODE=android ./smoke-cas-flow.sh` (custom scheme + PKCE + refresh token). The script uses
`curl --connect-to 10.0.2.2:9000:localhost:9000` by default and needs `python3`. Run both modes
after any change to `application.yml`, the service JSON, or the login templates — they are the
only automated check of the authorize → login → code → token path.
Evidence: smoke-cas-flow.sh (`MODE`, `CONNECT_TO_*`), README.md "Smoke script".

### Unit tests
_team-declared — not yet observed in this repo_
`mvn test` runs JUnit 5 tests from `src/test/java` via surefire; a single class:
`mvn -Dtest=DeviceCredentialStoreTest test`. No test dependencies exist in the pom yet — the first
change that adds tests must add JUnit 5, AssertJ and Mockito with `<scope>test</scope>`.

### Java version
Source/target is Java 21 (`java.version` property). A newer local JDK (25 at discovery time)
compiles fine; do not use language features newer than 21.
Evidence: pom.xml `<java.version>21</java.version>`.

### UNKNOWN — confirm with the team: lint / format
No formatter or linter (Spotless, Checkstyle, EditorConfig) is configured; there is no lint command.
