# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## What this is

`iu-java-util` is a multi-module Maven aggregate of independent JPMS (Java Platform Module System) utility libraries published under `edu.iu.util`. Every published module is a **named Java module** with a `module-info.java`; nothing here is intended to be consumed from the unnamed module.

Modules are versioned and released together (`7.1.1-SNAPSHOT` at the root, inherited by all children via `${project.version}` / `${iu-java-util.version}`).

## Build

Requires **JDK 25+** and **Maven 3.9+** (enforced by `maven-enforcer-plugin`). Compiler `release` is 17, the minimum for every module (set once in the root `pluginManagement`); `crypt/cli` and `oidc/provider` override it to 21.

```bash
mvn clean verify                       # full build: compile, test, javadoc, 100% coverage gate
mvn clean verify -DskipTests           # compile + javadoc only (also skips JaCoCo and Liquibase)
mvn verify -Dmaven.javadoc.skip        # tests + coverage, no javadoc
mvn -pl base -am verify                # one module and everything it depends on
mvn -pl crypt/impl verify              # one leaf module (deps must already be installed)
```

### Running tests

```bash
mvn -pl type/impl test                                   # unit tests only, no coverage gate
mvn -pl base test -Dtest=IuObjectTest                    # single test class
mvn -pl base test -Dtest=IuObjectTest#testRequire        # single test method
mvn test -Dtest=IuObjectTest -Dsurefire.failIfNoSpecifiedTests=false   # across the reactor
mvn -pl type/bundle verify                               # includes *IT.java via failsafe
```

Prefer the `test` phase while iterating: `verify` runs the JaCoCo gate, which fails on anything below full coverage and will mask the failure you are actually chasing.

### Two gates that fail builds routinely

1. **100% JaCoCo coverage.** `coverage-check` is bound to `verify` with `haltOnFailure`, requiring `INSTRUCTION` and `BRANCH` covered ratio of `1.000` and zero missed classes, per bundle (module). New code needs tests for every branch, including defensive ones. Reports land in `<module>/target/site/jacoco/index.html`.
2. **Javadoc with `failOnWarnings`.** `show=package`, so every package-private and public element needs complete Javadoc — `@param`, `@return`, `@throws` included. A missing tag fails the build.

### `site` cannot be built on its own

`site` builds the unified API reference over every published module, and it must run **last in a reactor that also contains those modules**. The aggregation works by unpacking each dependency's sources artifact and arranging the ones that are *also reactor projects* by module name, so javadoc can run in multi-module mode. `mvn -pl site package` logs `no reactor project: ...` for every dependency, falls back to a single flat source path, and dies with `too many module declarations found`. Use `mvn -pl site -am package` or a whole-reactor build instead.

### Profile quirk

The reactor's module list lives in a profile named `default` with `activeByDefault`, alongside a second `activeByDefault` profile named `scan` that redundantly lists `logging`. Because `activeByDefault` profiles deactivate as soon as any profile is selected explicitly, running `mvn -P<anything> ...` yields an empty reactor. Use `-pl` to scope a build, not `-P`.

### Local build failures that are not defects

CI runs in a clean container and does not see any of the following. Locally, all four are environmental — do not change code in response to them.

**Always `clean` before trusting a coverage result.** An incremental build leaves orphaned class files behind when javac renumbers anonymous classes, and JaCoCo analyzes every `.class` file it finds in `target/classes` — an orphan counts as a wholly uncovered class and fails `coverage-check`, while the class that actually ran reports 100%. The symptom is a missed-class count with no plausible source line. Compare class-file timestamps in `target/classes` if in doubt.

**Timing-sensitive tests.** Several tests assert on elapsed time, thread handoff, or queue drain. When a failure is at such an assertion, re-run that test alone and then its whole class; if both pass in isolation, it is a local timing artifact and can be skipped for the rest of the run. Coverage for that class then has to be confirmed separately from the full-reactor run.

**JaCoCo "do not match with execution data".** In modules whose tests mock their own classes (`saml/impl`, `oidc/client`), Mockito's inline mock maker retransforms those classes at load time, so the class-id recorded at runtime no longer matches the file on disk. Every class in the bundle reports as missed and coverage collapses to near zero while all tests pass. Verify those modules' coverage separately.

**External services.** `jdbc/pool` and `dao/impl` run Liquibase against PostgreSQL and fail at `update-database` without it. `redis/impl`'s `LettuceConnectionIT` enables itself whenever `REDIS_HOST` is set, and then also needs `REDIS_CACERT`, `REDIS_PORT`, and `REDIS_PASSWORD` — so a half-configured environment fails where an unconfigured one skips.

Exclude by **leaf path**, not by aggregator: `-pl '!dao,!jdbc'` names the two parent POMs, and Maven happily drops those while still building their children, so it reads as though it worked and changes nothing. The reactor is 53 modules; a correct exclusion drops the count.

Drop `site` along with anything else you exclude. It documents every published module and can only do so for modules present in the same reactor, so an excluded module leaves it failing with `module not found on module source path`.

```bash
# 50 modules, without the two that need PostgreSQL or the aggregate report
mvn -o clean verify -pl '!jdbc/pool,!dao/impl,!site' -fae
```

Prefer `--fail-at-end` for a whole-reactor run so one module's gate does not skip everything downstream, then disregard failures in modules the current change does not touch.

`git diff --ignore-cr-at-eol --name-only <base> -- <module>/` is the quick way to confirm a module is untouched. Note that `-w` alone does not reliably hide line-ending-only changes.

### CI

`.github/workflows/develop.yml`, `ephemeral-branch.yml` (`feature/**`) and `main.yml` run in a container with a `postgres` service (`-c max_prepared_transactions=10`) and publish javadoc plus aggregate coverage to GitHub Pages. Modules with database tests read `POSTGRES_HOST`, `POSTGRES_PORT`, `POSTGRES_USER`, and `POSTGRES_PASSWORD` from the environment — see `dao/` and `jdbc/`.

Each build compiles with javadoc first, then runs `mvn deploy -DdeployAtEnd=true` (develop, main) or `mvn verify` (feature), so nothing is deployed unless every module passes. Documentation is packaged whenever the compile step succeeds, even if tests fail, and published by a separate `publish-docs` job, the only job with `contents: write`. Workflows default to `contents: read`; secrets reach scripts through `env:`, never `${{ }}` inside `run:`.

A release is cut by pushing a `v*` tag on a commit in `main`'s history whose POM version equals the tag without its `v`; `main.yml` refuses any other tag. Its deploy job runs in the `release` environment, which should admit only `v*` tags. It mounts no host Maven repository: branch builds share one on the runner host, and a release must not run anything they could have planted there.

## Architecture

### Naming convention

Three parallel namespaces, consistently applied:

| Namespace | Meaning |
|---|---|
| `iu.util.*` | JPMS module name (`iu.util.crypt`, `iu.util.crypt.impl`) |
| `edu.iu.*` | **Public API** package, exported and supported |
| `iu.*` | **Implementation** package, exported only where the module system requires it |

The `base` module is the exception: its module name is `iu.util` and its package is plain `edu.iu`.

### The api/impl SPI split

Most functional areas are a directory containing an `api` and an `impl` child module:

```
crypt/api   -> module iu.util.crypt       exports edu.iu.crypt, exports iu.crypt.spi to impl
                                          uses iu.crypt.spi.IuCryptSpi
crypt/impl  -> module iu.util.crypt.impl  provides iu.crypt.spi.IuCryptSpi with iu.crypt.CryptSpi
```

The API module declares the SPI interface, restricts its export to the implementation module, and resolves it through `ServiceLoader`. Callers depend only on the `api` module at compile time and add the `impl` module to the runtime module path. `dao`, `jwt`, `redis`, and `type` follow the same shape. When an API and its implementation are loaded into a **non-system** `ModuleLayer`, the API module exposes an explicit initialization stub (for example `edu.iu.crypt.Init.init()`) that must be invoked while the implementation's `ClassLoader` is the thread context class loader.

### Dependency layering

```
base (iu.util)                        nothing beyond java.logging
 |- client            jakarta.json + java.net.http adapters, IuVault, IuHttp
 |   `- config        IuConfig — configuration interfaces bound to Vault secrets
 |- crypt -> jwt -> oidc
 |   |- session -> oidc, saml
 |   `- pki
 |- type/base -> type/api -> type/impl -> type/bundle -> type/loader
 |   `- logging       logging/impl is embedded in logging/api as an isolated component
 |- transaction, jdbc/pool, jdbc/monitor, dao
 |- el, redis
 `- test              JUnit 5 + Mockito support, consumed at test scope everywhere
```

`base` is the root of everything and deliberately depends on nothing but `java.logging`.

### Isolated module layers

Two modules ship their implementation as an assembly with a `bundle` classifier that is embedded in another artifact and loaded into a private `ModuleLayer` at runtime, rather than being placed on the application module path:

- `type/impl` is embedded in `type/bundle` (`iu-java-type`), which provides `IuTypeSpi`.
- `logging/impl` is copied into `logging/api` at `META-INF/component/` and loaded through `iu.util.type.base`.

Because of this, **submodule order in the parent POM is load-bearing**: `logging/pom.xml` builds `impl` before `api`, and `type/pom.xml` builds its test fixture components before `impl`.

## Testing conventions

Tests are plain classpath tests — there are no `module-info.java` files under `src/test`.

### `iu-java-test` changes how logging behaves in tests

Adding `iu-java-test` at test scope registers `edu.iu.test.IuTestSessionListener` (a JUnit `LauncherSessionListener`) and `IuTestExtension` through `ServiceLoader`. This installs `IuTestLogger`, which makes **any unexpected `Logger.log` call fail the test**. Expected log events must be declared, in order, and must match logger name exactly, level exactly, message as a regular expression, and thrown exception class exactly:

```java
IuTestLogger.expect("edu.iu.example.Service", Level.FINE, "started \\w+");
IuTestLogger.allow("edu.iu.example.Service", Level.FINER);  // optional, any number of times
```

Platform loggers (`org.junit`, `org.mockito`, `org.apiguardian`, `net.bytebuddy`, and similar) are exempt. Additional exemptions go in `src/test/resources/META-INF/iu-test.properties` under `iu.util.test.platformLoggers`.

### Build-time values in tests

`src/test/resources` is filtered, and `IuTest.properties()` / `IuTest.getProperty(key)` read `META-INF/iu-test.properties` from the classpath. This is how POM properties reach a test:

```properties
project.version=${project.version}
jakarta.json-api.version=${jakarta.json-api.version}
```

### Integration tests

`*IT.java` classes run under failsafe during `verify`, not surefire. They exist in `logging/api`, `redis/impl`, `type/bundle`, and `type/loader`. Integration tests that need external services skip themselves when configuration is absent — see `LettuceConnectionIT` gating on `redis.host`.

### Mocking

`IuTest.mockWithDefaults(Class)` produces a Mockito mock that still runs `default` interface methods. Use it when testing an interface whose behavior lives in its default methods.

## Conventions to follow when editing

- **Markdown is not hard-wrapped.** In every `.md` file, a paragraph is one line, however long, including the body of a bullet or numbered item. Editors soft-wrap it. The one exception is `LICENSE.md`, which `src/util/apply_license` reads to build the Java file headers, so its lines stay within the source line length.
- **BSD 3-Clause header.** Every `.java` file and `pom.xml` carries the full license header. Copy it from a sibling file when creating a new one.
- **Checked-exception handling.** Do not write `try`/`catch` boilerplate to convert exceptions. Use `edu.iu.IuException` with the `Unsafe*` functional interfaces: `IuException.unchecked(() -> ...)`, `IuException.checked(IOException.class, () -> ...)`.
- **Argument and state checks.** Use `edu.iu.IuObject`: `require`, `requireType`, `once` (assign a value only once), `first`, `assertNotOpen`, and the `hashCode`/`equals`/`compareTo` helpers rather than hand-rolled equivalents.
- **Environment access.** Only `edu.iu.IuRuntimeEnvironment` reads system properties and environment variables, and only for bootstrapping. Everything else goes through `edu.iu.config.IuConfig` backed by `edu.iu.client.IuVault`.
- **Configuration interfaces.** Implementation modules expose an `iu.<area>.config` package that is both `exports` and `opens` (for reflective JSON binding), containing interfaces registered with `IuConfig.registerInterface`. Follow that pattern rather than introducing new config mechanisms.
- **Optional dependencies.** Heavy or environment-specific dependencies are declared `requires static` in `module-info.java` and `provided`/`optional` in the POM — see `saml/impl` (OpenSAML), `redis/impl` (Lettuce), and `el` (commons-text).
