# gtfs-validator-api

Synchronous HTTP API for the [MobilityData Canonical GTFS Schedule Validator](https://github.com/MobilityData/gtfs-validator).

Submit a GTFS feed (by URL or upload) and receive the full validation report in a single
response, as JSON or as the rendered HTML document. The Spring Boot server code is
**generated from the OpenAPI schema** (`docs/GTFSValidatorAPI.yaml`) using the
`openapi-generator-maven-plugin` (spring generator, delegate pattern), and the endpoints are
implemented on top of the published validator core Maven artifacts
(`org.mobilitydata.gtfs-validator`).

This module replaces `gtfs-validator/web/service`.

## Versions

The API project version is **independent** of the validator core version:

| Version | Where | Current |
|---------|-------|---------|
| API project version | git tag `vX.Y.Z` (derived at build time) | see releases |
| Validator core (dependency) | `gtfs-validator.version` property | see `pom.xml` (see [Validator updates](#validator-updates)) |
| OpenAPI spec version | `docs/GTFSValidatorAPI.yaml` `info.version` | `2.0.0` |

The API project version is **derived from git** by the
[`maven-git-versioning-extension`](https://github.com/qoomon/maven-git-versioning-extension)
(configured in `.mvn/`): a release tag `vX.Y.Z` yields version `X.Y.Z`, while any
other build (commits on `main`, PRs, local checkouts) yields a patch-bumped
SNAPSHOT of the latest tag (e.g. `1.0.1-SNAPSHOT` after `v1.0.0`). The
`<version>` in `pom.xml` is only a placeholder and is never edited for a release —
see [Releasing](#releasing).

The validator core version is reported at runtime by `GET /v2/metadata`.

## Endpoints

Base path: `/v2`.

| Method | Path | Description |
|--------|------|-------------|
| `GET`  | `/metadata` | Service metadata (validator version, limits). |
| `POST` | `/validate` | Validate a feed by URL (`application/json` body `{url, countryCode?}`). |
| `POST` | `/validate-upload` | Validate an uploaded GTFS ZIP (`multipart/form-data`). |

Both validation endpoints negotiate the response format via the `Accept` header:

- `application/json` (default) — the structured `ValidationReport` (mirrors `report.json`).
- `text/html` — the rendered HTML report.
- any other value — `406 Not Acceptable`.

Interactive API docs (Swagger UI) are served at `/swagger-ui.html`; the raw spec at `/GTFSValidatorAPI.yaml`.

## Build & test

Requires JDK 17.

```bash
mvn clean package      # generate, compile, test, and build the executable jar
mvn test               # run the integration tests only
mvn verify             # also runs the spotless code-style check
```

### Building against a validator SNAPSHOT

The default build uses the stable validator core release (`gtfs-validator.version`
in `pom.xml`). To build against a pre-release **SNAPSHOT** of the validator core
instead, activate the opt-in `snapshot` profile and pass the snapshot version, for
example the newest one:

```bash
mvn -Psnapshot -Dgtfs-validator.version=$(scripts/latest-validator-snapshot.sh) clean package
```

The snapshot version is not pinned in `pom.xml`: the validator's snapshot version
changes with each of its releases (e.g. `8.1.1-SNAPSHOT` after `8.1.0`). Without
`-Dgtfs-validator.version`, the profile builds the stable release.

The profile enables the public [Maven Central snapshot repository][central-snapshots]
(no credentials needed) — required because Maven only resolves `-SNAPSHOT`
artifacts from repositories that explicitly enable snapshots. The API's own
version is unaffected; only the validator core dependency changes.

[central-snapshots]: https://central.sonatype.com/repository/maven-snapshots/

## Code style

Matches the [gtfs-validator](https://github.com/MobilityData/gtfs-validator) repo:
[google-java-format](https://github.com/google/google-java-format) (version `1.25.2`)
enforced via the Spotless Maven plugin. The check runs during `mvn verify`.

```bash
mvn spotless:apply     # auto-format sources
mvn spotless:check     # verify formatting (also part of `mvn verify`)
```

## Run locally

```bash
mvn spring-boot:run
# or
java -jar target/gtfs-validator-api-1.0.0.jar
```

The service listens on port `8080`.

### Examples

```bash
# Metadata
curl http://localhost:8080/v2/metadata

# Validate by upload (JSON report)
curl -X POST http://localhost:8080/v2/validate-upload \
  -F "file=@feed.zip" -F "countryCode=CA" \
  -H "Accept: application/json"

# Validate by upload (HTML report)
curl -X POST http://localhost:8080/v2/validate-upload \
  -F "file=@feed.zip" -H "Accept: text/html" -o report.html

# Validate by URL
curl -X POST http://localhost:8080/v2/validate \
  -H "Content-Type: application/json" \
  -d '{"url":"https://example.org/gtfs.zip","countryCode":"CA"}'
```

## Docker

```bash
docker build -t gtfs-validator-api:1.0.0 .
docker run --rm -p 8080:8080 gtfs-validator-api:1.0.0
```

Pass JVM options via `JAVA_OPTS`, e.g. `-e JAVA_OPTS="-Xmx4g"`.

### Memory

The image sets `-XX:MaxRAMPercentage=75.0`, so the heap can use 75% of the
container memory limit (the JVM default is 25%). To size it differently, pass
`-Xmx` or another percentage in `JAVA_OPTS`; it takes precedence over the default.

| Container memory limit | Max heap with the default |
|------------------------|---------------------------|
| 1 GiB                  | ~768 MiB                  |
| 2 GiB                  | ~1.5 GiB                  |
| 4 GiB                  | ~3 GiB                    |

A validation needs from a few hundred MB to over 1 GB of heap depending on the
feed, and concurrent validations add up. For reference, 8 concurrent validations
of a ~3 MB feed (~13k trips) peaked around 1.2 GB of heap and 1.7 GB of RSS, so
plan for at least 2 GiB when validations run in parallel, and more for large feeds.

Uploaded feeds and the generated reports are written to the temp directory
(`/tmp`). On platforms where it lives in memory (e.g. Cloud Run), those files
count against the same memory limit, so leave room for them: raise the limit or
lower the heap share, e.g. `-e JAVA_OPTS="-XX:MaxRAMPercentage=60.0"`.

To build an image against a validator-core SNAPSHOT, pass the `MAVEN_PROFILES`
build arg:

```bash
SNAPSHOT_VERSION=$(scripts/latest-validator-snapshot.sh)
docker build --build-arg MAVEN_PROFILES=snapshot \
  --build-arg GTFS_VALIDATOR_VERSION=$SNAPSHOT_VERSION \
  --build-arg VALIDATOR_COMMIT=$(scripts/validator-commit.sh $SNAPSHOT_VERSION) \
  -t gtfs-validator-api:snapshot .
```

`VALIDATOR_COMMIT` is the gtfs-validator commit the SNAPSHOT was built from (needs the
GitHub CLI). It changes with each upload of the SNAPSHOT (its version string does not),
so Docker rebuilds the Maven layers instead of reusing cached validator jars. Images
record it in the `org.mobilitydata.gtfs-validator.revision` label and index annotation:

```bash
docker buildx imagetools inspect ghcr.io/mobilitydata/gtfs-validator-api:<tag> \
  --format '{{ index .Manifest.Annotations "org.mobilitydata.gtfs-validator.revision" }}'
```

### Pre-built image

CI publishes multi-arch images (`linux/amd64`, `linux/arm64`) to the GitHub
Container Registry. The image tag encodes both the API version (derived from the
git tag) and the validator core version. Two variants are published per build:

| Variant | Example release tag | Example main-merge tag | Validator core |
|---------|--------------------|------------------------|----------------|
| Stable (`stable-core`) | `1.0.0-validator8.0.1` (+ `latest`) | `1.0.1-SNAPSHOT-validator8.0.1` | stable release |
| Snapshot (`snapshot-core`) | `1.0.0-validator8.0.2-SNAPSHOT` | `1.0.1-SNAPSHOT-validator8.0.2-SNAPSHOT` | pre-release SNAPSHOT |

The tag format is `<apiVersion>-validator<validatorCoreVersion>`: the `validator`
infix scopes the trailing version to the validator **core**, not the API (the two
versions evolve independently). Both variants are published on every merge to
`main` (as API snapshots, version a patch-bumped SNAPSHOT of the latest tag, e.g.
`1.0.1-SNAPSHOT`) and on every release (versioned
`X.Y.Z`); the stable variant additionally gets `latest` on releases only. The
snapshot variant is never tagged `latest`. See [Releasing](#releasing) for how
versions are produced.

#### Using the published images

The images live at `ghcr.io/mobilitydata/gtfs-validator-api`. They are public, so
no login is required to pull. Browse all available tags on the
[package page](https://github.com/MobilityData/gtfs-validator-api/pkgs/container/gtfs-validator-api).

**Stable** — recommended for normal use; built against a released validator core:

```bash
# `latest` always points at the most recent release
docker pull ghcr.io/mobilitydata/gtfs-validator-api:latest
docker run --rm -p 8080:8080 ghcr.io/mobilitydata/gtfs-validator-api:latest

# …or pin an exact, immutable version
docker run --rm -p 8080:8080 \
  ghcr.io/mobilitydata/gtfs-validator-api:1.0.0-validator8.0.1
```

**Snapshot** — for trying the latest validator core before it is released; built
against the newest `-SNAPSHOT` of the validator. The image is rebuilt every night
and its tag re-published, so re-pull to get the newest build:

```bash
docker pull ghcr.io/mobilitydata/gtfs-validator-api:1.0.0-validator8.0.2-SNAPSHOT
docker run --rm -p 8080:8080 \
  ghcr.io/mobilitydata/gtfs-validator-api:1.0.0-validator8.0.2-SNAPSHOT
```

Once a container is running, the API is available on port `8080` regardless of
which image you chose:

```bash
# Confirm which validator core the running image uses
curl http://localhost:8080/v2/metadata

# Validate a feed
curl -X POST http://localhost:8080/v2/validate-upload \
  -F "file=@feed.zip" -F "countryCode=CA" -H "Accept: application/json"
```

Pass JVM options via `JAVA_OPTS`, e.g. `-e JAVA_OPTS="-Xmx4g"`, and activate the
structured-logging profile with `-e SPRING_PROFILES_ACTIVE=json`. If you have
pinned the package to **private** visibility, authenticate first:

```bash
echo "$GITHUB_TOKEN" | docker login ghcr.io -u <username> --password-stdin
```

## Releasing

The API version is **derived from the git tag** at build time by the
[`maven-git-versioning-extension`](https://github.com/qoomon/maven-git-versioning-extension)
(see `.mvn/`); `pom.xml` keeps the placeholder `0.0.0-SNAPSHOT` and is **never**
edited by hand for a release. To cut a release and publish images:

1. Make sure `main` is green and the desired changes are merged.
2. Create and push a semver tag prefixed with `v`:

   ```bash
   git tag v1.0.0
   git push origin v1.0.0
   ```

   (Or publish a GitHub Release with that tag — either triggers the same flow.)
3. The `docker.yml` workflow then builds both variants and **publishes**:
   - stable: `ghcr.io/<owner>/gtfs-validator-api:1.0.0-validator<core>` **and** `:latest`
   - snapshot: `ghcr.io/<owner>/gtfs-validator-api:1.0.0-validator<coreSnapshot>`

Notes:
- Every merge to `main` publishes both variants as **API snapshots** (a
  patch-bumped SNAPSHOT of the latest tag, e.g. `1.0.1-SNAPSHOT-validator8.0.1`
  after `v1.0.0`), without moving `latest`.
- A release (`v*` tag / GitHub Release) publishes both variants **versioned**
  (`X.Y.Z-…`); the stable variant also updates `latest`.
- The snapshot variant is also rebuilt every night, or on a manual run of
  `docker.yml`, against the newest validator core SNAPSHOT.
- Pull requests build both variants to validate the Dockerfile but publish nothing.
  So does a manual run from any branch other than `main`: every branch builds as the
  same API SNAPSHOT version, so publishing from one would replace `main`'s image.
- The tag must match `v` + semver (e.g. `v1.2.3`); other tags don't set the version.

### What gets published when

Image tags follow `<apiVersion>-validator<validatorCoreVersion>`. The **API version**
comes from git (a release tag, or a patch-bumped SNAPSHOT of the latest tag
otherwise) and the **validator core version** comes from the build variant. These
are independent: a `main` build is an *API snapshot*, which is not the same thing
as the validator-core snapshot.

**On merge to `main`** the API version resolves to a patch-bumped SNAPSHOT of the
latest tag (e.g. `1.0.1-SNAPSHOT` after `v1.0.0`), so both variants publish as API
snapshots (and `latest` is not moved):

| Variant | Tag |
|---------|-----|
| stable-core | `1.0.1-SNAPSHOT-validator8.0.1` |
| snapshot-core | `1.0.1-SNAPSHOT-validator8.0.2-SNAPSHOT` |

**On release** (`vX.Y.Z` tag / GitHub Release) the API version resolves to `X.Y.Z`:

| Variant | Tag |
|---------|-----|
| stable-core | `X.Y.Z-validator8.0.1` **+ `latest`** |
| snapshot-core | `X.Y.Z-validator8.0.2-SNAPSHOT` |

**On pull requests** both variants build (to validate the Dockerfile) but nothing is
published.

## Validator updates

- **GTFS validator release:** once the release is on Maven Central, Dependabot
  (`.github/dependabot.yml`) opens a PR bumping `gtfs-validator.version`. Check the
  PR's build, merge it, then cut a release (see [Releasing](#releasing)) so that
  `latest` uses the new validator.
- **Merge to the validator's `master`:** nothing to do. A new validator core SNAPSHOT is
  published, and the nightly `docker.yml` run rebuilds the snapshot image against
  it. To rebuild it right away, run `docker.yml` manually on `main` (Actions tab,
  _Run workflow_).

Dependabot also keeps the other dependencies up to date: one grouped PR for the
other Maven dependencies (daily), one for GitHub Actions and one for the Dockerfile
base images (weekly, minor and patch only so the image stays on Java 17).

## Continuous integration

GitHub Actions workflows live in `.github/workflows/`:

| Workflow | Trigger | Purpose |
|----------|---------|---------|
| `build.yml` | push / PR to `main`/`master`, manual | `mvn clean verify` — OpenAPI generation, compile, integration tests and the Spotless code-style check; uploads the built jar. |
| `docker.yml` | push / PR / tag `v*` / release; nightly and manual (snapshot variant only) | Builds two image variants (stable and validator-SNAPSHOT) via a matrix, multi-arch. On non-PR events it pushes to `ghcr.io/<owner>/gtfs-validator-api` tagged `<api>-validator<core>`: `main` merges publish API snapshots (a patch-bumped SNAPSHOT of the latest tag, e.g. `1.0.1-SNAPSHOT-…`), releases publish versioned images with `latest` on the stable variant. PRs build both but push neither. See [Releasing](#releasing). |
| `cleanup-images.yml` | weekly, manual (dry run by default) | Deletes untagged images older than 7 days from the GHCR package (left behind each time a moving tag such as the nightly snapshot is re-pushed). Tagged images are kept. |

## Configuration

Key properties (see `src/main/resources/application.properties`):

| Property | Default | Description |
|----------|---------|-------------|
| `openapi.gTFSValidator.base-path` | `/v2` | API base path. |
| `spring.servlet.multipart.max-file-size` | `-1` (unlimited) | Max upload size; set a concrete value to cap it. |
| `gtfs.validator.limits.max-upload-bytes` | _(unset)_ | `maxUploadBytes` advertised in `/metadata`. |
| `gtfs.validator.limits.max-requests-per-minute` | _(unset)_ | `maxRequestsPerMinute` advertised in `/metadata`. |
| `gtfs.validator.limits.max-concurrent-validations` | _(unset)_ | Max validations running at the same time; further requests get `429`. Advertised in `/metadata`. Unset means no limit. |
| `gtfs.validator.limits.retry-after-seconds` | `30` | `Retry-After` value sent with that `429`. |
| `gtfs.validator.url.allow-private-addresses` | `false` | Let `/validate` download feeds from loopback, private and link-local addresses (including redirects). Keep it off on public deployments; turn it on only to validate feeds hosted on an internal network. |

## Logging

By default the service logs human-readable plain text to the console — convenient for
local development. Activate the `json` profile to switch the console to **structured
JSON** (one object per line, with `severity`, `message`, ISO-8601 `timestamp`, logger,
thread, MDC values and structured key/value pairs; exception stack traces are folded
into `message`). This format is understood by cloud log aggregators that parse stdout.

```bash
# Local: plain text (default, no profile)
mvn spring-boot:run

# Structured JSON (e.g. in a container / cloud)
SPRING_PROFILES_ACTIVE=json java -jar target/gtfs-validator-api-*.jar
# or in Docker:
docker run -e SPRING_PROFILES_ACTIVE=json -p 8080:8080 gtfs-validator-api:1.0.0
```

Implemented with Spring Boot's built-in [structured logging](https://docs.spring.io/spring-boot/reference/features/logging.html#features.logging.structured)
(no extra dependencies); see `JsonLogFormatter` and `application-json.properties`.

Logs from the validator core and other libraries are captured in the same format:
the core logs via Flogger/`java.util.logging`, which Spring Boot bridges to SLF4J →
Logback → this formatter. (The pom excludes the stray `commons-logging` jar pulled in
by `commons-validator` so JCL is handled by `spring-jcl` and not emitted as raw,
non-JSON lines.)

## Project layout

```
docs/GTFSValidatorAPI.yaml                  # OpenAPI single source of truth (generator input + served spec)
src/main/java/.../api/Application.java       # Spring Boot entry point
src/main/java/.../api/handler/              # delegate handlers + validator integration
src/main/java/.../api/logging/              # structured JSON log formatter (json profile)
target/generated-sources/openapi/           # generated API interfaces + models
target/classes/static/GTFSValidatorAPI.yaml # spec copied here at build time, served at /GTFSValidatorAPI.yaml
```