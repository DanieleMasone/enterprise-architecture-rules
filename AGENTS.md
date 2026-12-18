# Repository guide

## Product and API

Enterprise Architecture Rules is published on Maven Central as `io.github.danielemasone:enterprise-architecture-rules:1.0.0` and uses the Java package `io.github.danielemasone.archrules`. Keep installation examples on the published stable version when development moves to a snapshot. Keep a single producer Maven module and a standard Apache-2.0 library JAR. The public repository is `DanieleMasone/enterprise-architecture-rules` on `main`. GitHub Pages is deployed.

Return `ArchRule` from policy factories and use supported ArchUnit APIs. Keep configuration immutable, evaluation stateless, and implementation types private or package-private. Keep the public API compact and document factory behavior and validation in Javadoc. The [architecture decision](docs/adr/0002-enterprise-architecture-policies.md) records the package structure and delegation choices.

## Build and dependencies

- The development POM uses `1.0.1-SNAPSHOT` and SCM tag `HEAD`. Advance the explicit baseline and development version together after independently verifying each published release.
- Use `./mvnw -B -ntp clean verify` on JDK 21. Keep the producer at `--release 21` when testing on an approved JDK 25. Claim only the combinations actually verified.
- Run `python3 scripts/compatibility.py --baseline 1.0.0` after verification with the same JDK and optional dependency cache. Follow the [compatibility policy](docs/release.md#compatibility-policy) for baseline changes and record argument review. Keep the binary consumer isolated from Surefire counts and enforce the gate before signing.
- Keep ArchUnit core as the sole direct production dependency and JUnit and test engines at test scope. Keep application frameworks, runtime infrastructure, custom bytecode and graph engines, and logging implementations outside the library.
- Review dependencies and tooling manually. Exclude update bots, recurring checks, and automated dependency PRs.
- Keep generated files, reports, and fixture builds under `target/`. Preserve ignore exceptions for Java packages named `target`. Keep IDE and AI-tool state local.

## Architecture and tests

- Use native package matching and direct dependency semantics. Validate every required selector over ordinary classes in the supplied import. Keep matching descriptors in dependency evaluation and keep the native package-annotation regression.
- Check scoped layer and module ownership explicitly. Report stale selectors, ambiguous ownership, and dependency violations with actionable messages and native dependency descriptions.
- Use synthetic positive and negative fixtures with explicit class-import assertions. Preserve native ArchUnit controls and verify the assembled JAR by Maven coordinates across the packaged consumer reactor. Keep Jupiter, `@ArchTest`, composition, repeated evaluation, and empty and partial import coverage.
- Review JaCoCo line and branch gaps for observable risks. Keep the English README, User Guide, and public Javadoc synchronized with behavioral changes. Preserve historical pilot evidence in the ADRs.
- Keep merged consumer evidence in [Consumer examples](docs/consumer-examples.md#published-100-integrations). Cite the exact consumer commit, test source and hosted run. Keep consumer test counts separate from library metrics and record any consumer-specific dependency exceptions.

## Confidentiality and release

- Use public sources and synthetic code only. Preserve existing Java, Maven, network, Git, and IDE configuration. Keep internal URLs, credentials, signing material, private settings, and workstation metadata out of source, reports, and artifacts.
- Capture Maven output before reporting it. Expose sanitized summaries. Inspect the Wrapper URL and checksum, all project POMs, and the assembled artifact. Keep verification installs in the isolated consumer repository under `target/`.
- Keep the [CI dependency cache](docs/release.md#documentation-and-reporting-build) read-only for the child Maven process. Require the candidate's exact location and bytes even on a cache hit. Keep cache reuse opt-in and release builds independent.
- Keep Actions pinned to verified upstream SHAs. Run the Wrapper once per Java matrix lane and assemble Pages from the Java 21 lane. Use the checked-in CodeQL Advanced Setup workflow for Java, Actions, and Python in no-build mode.
- Validate specific standard Javadoc resource paths and scan the contents of every file. Compare Maven compatibility results separately from hosted artifact and Pages checks.
- Use Python 3.11 or later for the documented Pages build and keep the hash-pinned Markdown dependency in its local virtual environment. Keep one Pages assembly path and one canonical Markdown guide. Generate `/user-guide/` and its `/guide/` compatibility route from that guide, including published anchors. Derive Java test and coverage figures from one verified build. Keep generated Pages, Javadoc, and coverage out of Git.
- Follow the [release process](docs/release.md). Keep signing and Portal credentials in the protected release environment. Inspect the exact offline bundle before any authorized submission. The maintainer publishes validated deployments manually in the Portal.
