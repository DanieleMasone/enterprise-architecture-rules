# Release process

## 1.0.0 release candidate

The POM declares `1.0.0` and names `v1.0.0` as its intended SCM tag. Publication is pending. Keep installation examples and the comparison baseline on 0.1.0 until the new Central artifacts have been independently verified.

The [Java 21 and 25 checks](https://github.com/DanieleMasone/enterprise-architecture-rules/actions/runs/50071359608) and [CodeQL](https://github.com/DanieleMasone/enterprise-architecture-rules/actions/runs/50071359512) passed on `fb2e22b` before release preparation. Require fresh results on the release pull request and merged commit. Recheck Central availability and tag absence before creating the protected tag.

## 0.1.0 publication history

The first stable release, `io.github.danielemasone:enterprise-architecture-rules:0.1.0`, is available on [Maven Central](https://central.sonatype.com/artifact/io.github.danielemasone/enterprise-architecture-rules/0.1.0). Tag [v0.1.0](https://github.com/DanieleMasone/enterprise-architecture-rules/tree/v0.1.0) points to `899fe9f911fe42a62f42d4f24a896f6474b890a5`.

The [release workflow](https://github.com/DanieleMasone/enterprise-architecture-rules/actions/runs/47224530563) verified the tag on Java 25, built and signed the artifacts on Java 21, inspected the exact bundle, and submitted it for validation. The maintainer published the validated deployment manually.

A separate Java 21 consumer started with an empty local Maven repository and resolved the published dependency at test scope. The downloaded library POM and JAR matched the [public files](https://repo.maven.apache.org/maven2/io/github/danielemasone/enterprise-architecture-rules/0.1.0/) byte for byte. All 14 consumer tests passed, including checks for expected architecture violations.

The earlier `54ecdec` development baseline passed [CI and Pages deployment](https://github.com/DanieleMasone/enterprise-architecture-rules/actions/runs/47208092529) and [CodeQL](https://github.com/DanieleMasone/enterprise-architecture-rules/actions/runs/47208092347). The maintainer verified the Sonatype namespace before release.

Form Schema Runtime informs the separate verification and release workflows. Enterprise Architecture Rules uses the official Maven Central Portal for Maven distribution. [Form Schema Runtime release process](https://danielemasone.github.io/form-schema-runtime/docs/release-process/)

## Verify GitHub delivery settings

1. Run the [local checks](../README.md#local-verification) and confirm that GitHub Actions permits the pinned upstream actions. Require both `Verify (Java 21)` and `Verify (Java 25)` in branch protection or the applicable ruleset. Review who can create tags matching `v*` separately from the rules protecting existing tags against updates and deletion.
2. Use **GitHub Actions** as the Pages source and keep the `github-pages` environment restricted to `main`. After a successful deployment, check the landing page, both guide routes, Javadoc, coverage, and dynamic badge metadata. [GitHub Pages workflow configuration](https://docs.github.com/en/pages/getting-started-with-github-pages/using-custom-workflows-with-github-pages)
3. Use the checked-in `.github/workflows/codeql.yml` as the sole CodeQL configuration. If Default Setup is enabled, disable it so the checked-in workflow can upload results. Verify the Java, Actions, and Python analyses in **Actions → CodeQL**. [CodeQL setup guidance](https://docs.github.com/en/code-security/reference/code-scanning/troubleshoot-analysis-errors/two-codeql-workflows)
4. Confirm private vulnerability reporting and use the protected `maven-central` environment. Restrict the environment to the `main` branch and require a reviewer. Apply prevention of self-review where your release reviewer arrangement supports it. [Environment protection rules](https://docs.github.com/en/actions/managing-workflow-runs-and-deployments/managing-deployments/managing-environments-for-deployment)

Java no-build includes `src/main/java`, `src/test/java`, and the Java sources under `src/it/consumer`. The hosted scan read 11 Maven classpath entries and reported another inference step without identifying the affected packages. A Java manual build with `./mvnw -B -ntp test-compile` would trace producer sources and tests only. Maven filters and compiles the consumer fixture later in the lifecycle. Keep no-build for the wider source scope unless extraction diagnostics identify a gap that justifies a targeted build. [Verified CodeQL run](https://github.com/DanieleMasone/enterprise-architecture-rules/actions/runs/47203452012) · [CodeQL build modes](https://docs.github.com/en/code-security/reference/code-scanning/codeql/build-options-for-compiled-languages)

## Documentation and reporting build

Maven owns test execution and generates the native Javadoc and JaCoCo reports. The [local verification commands](../README.md#local-verification) run the artifact gate, compile the documented Java examples, and assemble and audit Pages. The Java 21 lane supplies the site evidence. The landing page reads its producer and consumer test counts from that lane's Surefire XML and coverage from JaCoCo XML. The paired Java 25 lane verifies compatibility independently.

Both CI lanes pass the Maven repository cached by [setup-java](https://github.com/actions/setup-java#caching-packages-dependencies) to `scripts/build.py verify` with `--dependency-cache`. Use the same option for `scripts/compatibility.py` and `scripts/build.py examples`. The [Maven Resolver chain](https://maven.apache.org/resolver/apidocs/org/eclipse/aether/util/repository/ChainedLocalRepositoryManager.html) checks the fresh `target/consumer-repository` first and uses the producer repository as a read-only fallback. Repository origin checks stay enabled. The consumer downloads missing dependencies into its own repository, so consumer-only dependencies can still require network access.

The producer installs the assembled POM and JAR into the fresh repository before starting the child. The consumer checks the loaded library path and compares both files byte for byte with the build outputs. The artifact audit repeats the comparison. CI never caches the consumer repository. The default local build and release workflow use no fallback.

Python assembles Pages in one pass so it can render the canonical Markdown, rewrite its links, extract the audited Javadoc, and validate the final routes and file contents. The same guide is rendered at `/user-guide/` and `/guide/` with its existing anchors. Maven resource copying would still leave these rendering and validation steps, and the native Maven reports already provide the detailed quality evidence.

When `python3 scripts/build.py verify` fails, it reports the Maven exit status and failure categories. CI captures nested causes from both Maven processes and reports only recognized public coordinates, goals, bounded HTTP codes and diagnostic categories. A plugin resolution failure can occur before a child goal starts. The parent `exec` failure alone cannot identify the transport cause. Verification runs once. Release bundle failures report categories only.

For troubleshooting a Javadoc archive failure, check the fingerprint from the audit against the candidate archive entry paths locally. The first hosted run exposed two extensionless Temurin legal notices. The validator now recognizes those exact entries and keeps disclosure and archive safety checks active. [Historical CI run](https://github.com/DanieleMasone/enterprise-architecture-rules/actions/runs/47119865338)

## Configure the release environment

Add these environment secrets only in `maven-central`.

| Secret | Value |
| --- | --- |
| `RELEASE_GPG_PRIVATE_KEY` | ASCII-armored private key or signing-subkey export including the expected primary identity |
| `MAVEN_GPG_PASSPHRASE` | Passphrase for the signing key |
| `CENTRAL_TOKEN_USERNAME` | Central Portal user-token username |
| `CENTRAL_TOKEN_PASSWORD` | Central Portal user-token password |

Set the environment variable `GPG_SIGNING_FINGERPRINT` in **Variables** to the full primary fingerprint in hexadecimal. Make the corresponding public key available for Central validation. Keep Portal credentials out of Maven settings. The upload step receives them directly from the protected GitHub environment. [Central signing requirements](https://central.sonatype.org/publish/requirements/), [Central Portal user token](https://central.sonatype.org/publish/generate-portal-token/)

<a id="prepare-and-submit-010"></a>

## Prepare and submit a new version

1. Choose an unpublished stable version. Run unsigned local verification and the [compatibility gate](#compatibility-policy). Review the API report, POM, changelog and generated artifacts. Open a pull request from `release/<version>` to `main`. Merge after the required reviews and the hosted Java and CodeQL checks pass.
2. Verify the Java matrix, CodeQL, and Pages deployment on the merged `main` commit. Create and push the protected `v<version>` tag at that exact commit. Dispatch **Maven Central release review** from `main` with the numeric version, omitting the `v` prefix. The workflow verifies the POM, exact tag, and ancestry against the dispatched `main` commit. Only HTTP 404 for the exact POM establishes absence from Central.
3. Review the environment deployment. The workflow runs verification with Java 25 before reaching the protected job. The protected job verifies Java 21, signs the binary, sources, Javadoc, and POM, and uses Central Publishing Maven Plugin 0.12.0 with `skipUpload` bound to Maven `verify` to assemble a local ZIP. Run Maven in normal mode. The official goal requires online mode, and `skipUpload` prevents transmission during assembly. The workflow checks the exact entries, checksums, signer identity, and disclosure rules, then compares the inspected SHA-256 with the bytes sent to the Portal. [Central Maven plugin](https://central.sonatype.org/publish/publish-portal-maven/#skipupload)
4. The official Publisher API receives the checked bundle as `USER_MANAGED`. The upload returns HTTP 201 with a deployment ID. The workflow polls the status endpoint until validation succeeds, fails, or exceeds the polling window. After reviewing a `VALIDATED` deployment in the Portal, the maintainer decides whether to publish manually. Check existing deployments before retrying any ambiguous upload or response failure. [Central Publisher API](https://central.sonatype.org/publish/publish-portal-api/)

## After publication

Confirm the deployment reached `PUBLISHED`. Resolve the new version from Maven Central using an empty consumer repository and run representative architecture checks. Update the installation examples, site, and security policy. Record the confirmed publication date in the changelog. Keep consumer examples on the stable version when development moves to a snapshot. Publish corrections under a new version.

## Compatibility policy

The public contract in `io.github.danielemasone.archrules` covers all public overloads on `PackageBoundaries`, `DependencyRules`, `LayerRules`, `ModuleRules`, and `CycleRules`. Each returns ArchUnit's `ArchRule`. It also covers `PackageSelector.required`, `optional`, `pattern()` and `isRequired()`, the records `LayerRules.Layer`, `LayerRules.Direction` and `ModuleRules.Module`, and `LayerRules.Mode` with `ALLOW_ONLY` and `FORBID_LIST`. Private and package-private support and the consumer fixture may change independently.

Use published `0.1.0` as the required baseline through the first `1.0.0` release. Starting with 1.0.0, use semantic versioning. Incompatible source, binary or documented behavior changes require a major release. Use minor releases for compatible additions and patch releases for compatible fixes.

| Contract | What to verify |
| --- | --- |
| Source | Recompile unchanged examples and consumer tests. Preserve generic types, varargs, overload resolution, enum switches and record component names, types and order. |
| Binary | Compare public classes and member descriptors, including canonical constructors and generated accessors. Run consumers compiled against the baseline with only the candidate library JAR at runtime. |
| Behavior | Preserve immutable configuration, validation, rule outcomes, native evidence and composition as described in the [User Guide](user-guide.md#diagnosing-failures-and-limits). Test argument roles even when swapping two lists would leave the JVM descriptor unchanged. |
| Java and ArchUnit | Keep producer bytecode at Java 21. Verify ArchUnit 1.5.1 on Java 21 and 25 with the corresponding consumer bytecode target. Verify additional combinations before claiming support. |

### Running the gate

Ordinary `clean verify` runs the behavioral suite and compiles and runs the packaged consumer with the candidate at test scope. After that build, run `python3 scripts/compatibility.py --baseline 0.1.0` with the same JDK. Include the same `--dependency-cache` path if used. Pull requests and pushes to `main` require both steps on Java 21 and 25. The release workflow checks the verified tag on Java 25 before the protected job. On Java 21 the `central-release` profile runs the gate at `post-integration-test`, after the consumer and before signing and bundle assembly in `verify`.

The script fetches the explicit baseline and [japicmp CLI](https://siom79.github.io/japicmp/CliTool.html) 0.28.0 from Maven Central over HTTPS and verifies both SHA-256 pins on every run. Maven clean removes the local copies. The script checks embedded coordinates, the staged POM and JAR, and the producer class files. It compares public types using the resolved ArchUnit and SLF4J API JARs on both sides. Inspect `target/compatibility/api.xml` for changes, including compatible additions. A tool failure or an incompatible binary or source flag fails the gate. The XML check covers generic changes that can leave the tool exit status at zero.

The script compiles the unchanged test sources and a small JUnit launcher once against the baseline into a temporary `target/test-classes` directory. A separate JVM runs those classes with only the staged candidate supplying the library. It reuses the fixture's application outputs, engines and identity assertions. The launcher supplies the same version and repository properties as Surefire. The gate checks library origin, record component names and order, successful test identities by engine, and class file hashes before and after execution. These results stay separate from Surefire, JaCoCo and Pages totals.

### Reviewing changes

Review the roles of `Direction(origin, target)`, `Layer(name, packages)` and `Module(name, packages, apiPackages, allowedModules)` even when erased descriptors match. Check behavior against the regression suite and User Guide. The fixture samples real call patterns and cannot prove every downstream overload, exhaustive switch or behavioral outcome. Preserve diagnostic meaning without freezing entire messages.

After publishing and independently verifying 1.0.0 and each subsequent compatible release, review the new Central JAR and SHA-256. Update the pin, explicit baselines in both workflows and the release profile, regression controls and commands together in a reviewed change. Never select a release dynamically. Review both comparison classpaths before changing ArchUnit. A later intentional breaking major requires a separate approved policy change, an inventory of breaks, migration guidance and updated tests before release preparation. There is no workflow switch to waive failures.
