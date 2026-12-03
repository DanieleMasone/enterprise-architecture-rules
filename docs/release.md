# Release process

The first stable release is prepared as `io.github.danielemasone:enterprise-architecture-rules:0.1.0`. Maven Central publication is pending. The Java 21 and 25 CI matrix and Pages deployment passed on the `54ecdec` development baseline. The maintainer has verified the Sonatype namespace. [Verified CI and deployment](https://github.com/DanieleMasone/enterprise-architecture-rules/actions/runs/47208092529)

Form Schema Runtime informs the separate verification and release workflows. Enterprise Architecture Rules uses the official Maven Central Portal for Maven distribution. [Form Schema Runtime release process](https://danielemasone.github.io/form-schema-runtime/docs/release-process/)

## Verify GitHub delivery settings

1. Run the [local checks](../README.md#local-verification) and confirm that GitHub Actions permits the pinned upstream actions. Require both `Verify (Java 21)` and `Verify (Java 25)` in branch protection or the applicable ruleset. Protect release tags matching `v*` from unauthorized changes.
2. Use **GitHub Actions** as the Pages source and keep the `github-pages` environment restricted to `main`. After a successful deployment, check the landing page, both guide routes, Javadoc, coverage, and dynamic badge metadata. [GitHub Pages workflow configuration](https://docs.github.com/en/pages/getting-started-with-github-pages/using-custom-workflows-with-github-pages)
3. Use the checked-in `.github/workflows/codeql.yml` as the sole CodeQL configuration. If Default Setup is enabled, disable it so the checked-in workflow can upload results. Verify the Java, Actions, and Python analyses in **Actions → CodeQL**. [CodeQL setup guidance](https://docs.github.com/en/code-security/reference/code-scanning/troubleshoot-analysis-errors/two-codeql-workflows)
4. Confirm private vulnerability reporting and use the protected `maven-central` environment. Restrict the environment to the `main` branch and require a reviewer. Apply prevention of self-review where your release reviewer arrangement supports it. [Environment protection rules](https://docs.github.com/en/actions/managing-workflow-runs-and-deployments/managing-deployments/managing-environments-for-deployment)

Java no-build includes `src/main/java`, `src/test/java`, and the Java sources under `src/it/consumer`. The hosted scan read 11 Maven classpath entries and reported another inference step without identifying the affected packages. A Java manual build with `./mvnw -B -ntp test-compile` would trace producer sources and tests only. Maven filters and compiles the consumer fixture later in the lifecycle. Keep no-build for the wider source scope unless extraction diagnostics identify a gap that justifies a targeted build. [Verified CodeQL run](https://github.com/DanieleMasone/enterprise-architecture-rules/actions/runs/47203452012) · [CodeQL build modes](https://docs.github.com/en/code-security/reference/code-scanning/codeql/build-options-for-compiled-languages)

## Documentation and reporting build

Maven owns test execution and generates the native Javadoc and JaCoCo reports. The [local verification commands](../README.md#local-verification) run the artifact gate, compile the documented Java examples, and assemble and audit Pages. The Java 21 lane supplies the site evidence. The landing page reads its producer and consumer test counts from that lane's Surefire XML and coverage from JaCoCo XML. The paired Java 25 lane verifies compatibility independently.

Python assembles Pages in one pass so it can render the canonical Markdown, rewrite its links, extract the audited Javadoc, and validate the final routes and file contents. The same guide is rendered at `/user-guide/` and `/guide/` with its existing anchors. Maven resource copying would still leave these rendering and validation steps, and the native Maven reports already provide the detailed quality evidence.

When `python3 scripts/build.py verify` fails, it reports the Maven exit status and failure categories. Where Maven supplies recognizable details, the summary also shows the producer or packaged-consumer scope, a known public goal or artifact coordinate, and bounded HTTP or network diagnostics. Release bundle failures report categories only. Full Maven output belongs in a private terminal.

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

## Prepare and submit 0.1.0

1. Run unsigned local verification and review the prepared POM, changelog, and generated artifacts. Open a pull request from `release/0.1.0` to `main`. Merge after the required reviews and the hosted Java and CodeQL checks pass.
2. Verify the Java matrix, CodeQL, and Pages deployment on the merged `main` commit. Create and push the protected `v0.1.0` tag at that exact commit. Dispatch **Maven Central release review** from `main` with `version=0.1.0`. The workflow verifies the POM, exact tag, and ancestry against the dispatched `main` commit. Only HTTP 404 for the exact POM establishes absence from Central.
3. Review the environment deployment. The workflow runs verification with Java 25 before reaching the protected job. The protected job verifies Java 21, signs the binary, sources, Javadoc, and POM, and uses Central Publishing Maven Plugin 0.12.0 with `skipUpload` bound to Maven `verify` to assemble a local ZIP. Run Maven in normal mode. The official goal requires online mode, and `skipUpload` prevents transmission during assembly. The workflow checks the exact entries, checksums, signer identity, and disclosure rules, then compares the inspected SHA-256 with the bytes sent to the Portal. [Central Maven plugin](https://central.sonatype.org/publish/publish-portal-maven/#skipupload)
4. The official Publisher API receives the checked bundle as `USER_MANAGED`. The upload returns HTTP 201 with a deployment ID. The workflow polls the status endpoint until validation succeeds, fails, or exceeds the polling window. After reviewing a `VALIDATED` deployment in the Portal, the maintainer decides whether to publish manually. Check existing deployments before retrying any ambiguous upload or response failure. [Central Publisher API](https://central.sonatype.org/publish/publish-portal-api/)

## After publication

Confirm the deployment reached `PUBLISHED`. Resolve `0.1.0` from Maven Central using a clean consumer repository and run representative architecture checks. Then update the installation status in the README, User Guide, and site, list `0.1.0` as supported in the security policy, and record the actual publication date in the changelog. If a published release requires correction, publish a new version.

## Compatibility policy

| Contract | What to verify |
| --- | --- |
| Source | Recompile consumer examples and packaged-consumer tests against the new public API |
| Binary | Compare the production JAR with the latest applicable public release |
| Behavioral | Preserve selector, dependency, violation, and composition semantics covered by regression tests |
| ArchUnit | Run consumer verification for every combination claimed in the compatibility documentation |
| Java | Keep producer bytecode at Java 21 and run the fixture against each supported runtime and consumer bytecode target |

The first published JAR establishes the binary baseline. After it is available from Central, add an opt-in `japicmp` comparison to release verification. Pin the tool, require a previous version explicitly, and fail for unintended public API breaks. `japicmp` fits a single Java JAR because it compares classes directly. Revapi is an alternative if the project later needs its extensible analysis or filter model. Keep the fixture and package-private support outside the public contract. [japicmp](https://siom79.github.io/japicmp/), [Revapi](https://revapi.org/revapi-site/main/index.html)
