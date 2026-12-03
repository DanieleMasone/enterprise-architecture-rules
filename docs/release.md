# Release process

The project is at `0.1.0-SNAPSHOT`. The first release is planned as `io.github.danielemasone:enterprise-architecture-rules:0.1.0`. The maintainer has verified the Sonatype namespace. GitHub provisioning and deployment are pending.

Form Schema Runtime informs the separate verification and release workflows. Enterprise Architecture Rules uses the official Maven Central Portal for Maven distribution. [Form Schema Runtime release process](https://danielemasone.github.io/form-schema-runtime/docs/release-process/)

## Provision GitHub

1. Create the empty public repository `DanieleMasone/enterprise-architecture-rules`. Inspect the candidate files and run the [local checks](../README.md#local-verification). Stage, commit, and push the verified source to `main` when ready. The initial commit can be titled `Prepare Enterprise Architecture Rules for its first release`.
2. Set `main` as the default branch. Enable GitHub Actions for the pinned upstream actions in the workflows. After the first CI run, require both `Verify (Java 21)` and `Verify (Java 25)` in branch protection or the applicable ruleset. Protect release tags matching `v*` from unauthorized creation or changes.
3. In **Settings → Pages**, select **GitHub Actions** as the source. Restrict the `github-pages` environment to `main`. Run CI on `main` and verify the site, Javadoc, coverage, and the badge metadata before adding any corresponding public badges. [GitHub Pages workflow configuration](https://docs.github.com/en/pages/getting-started-with-github-pages/using-custom-workflows-with-github-pages)
4. Use **Code scanning → Advanced Setup** with the checked-in CodeQL workflow. If Default Setup is enabled, disable it before using Advanced Setup. Check that the Java analysis resolves its Maven dependencies. Java no-build is the initial configuration because the producer has no generated application source. If hosted extraction is incomplete, switch the Java lane alone to manual build with the smallest compile command that supplies the missing context. [CodeQL build modes](https://docs.github.com/en/code-security/how-tos/find-and-fix-code-vulnerabilities/manage-your-configuration/codeql-for-compiled-languages)
5. Enable private vulnerability reporting and create the protected `maven-central` environment. Restrict the environment to the `main` branch and require a reviewer. Apply prevention of self-review where your release reviewer arrangement supports it. [Environment protection rules](https://docs.github.com/en/actions/managing-workflow-runs-and-deployments/managing-deployments/managing-environments-for-deployment)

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

1. Verify the hosted Java matrix, CodeQL workflow, and Pages deployment. Review the dependency trees, public API, and generated artifacts. Update the POM to `0.1.0`, set its SCM tag to `v0.1.0`, and use a fixed release build timestamp. Update the changelog for the release.
2. Commit the release preparation on `main` and create `v0.1.0` at that commit. Dispatch **Maven Central release review** from `main` with `version=0.1.0`. The workflow verifies the POM, exact tag, and ancestry against the dispatched `main` commit. It aborts if the exact POM already exists on Central. Only HTTP 404 establishes absence.
3. Review the environment deployment. The workflow runs verification with Java 25 before reaching the protected job. The protected job verifies Java 21, signs the binary, sources, Javadoc, and POM, and uses Central Publishing Maven Plugin 0.12.0 with `skipUpload` bound to Maven `verify` to assemble a local ZIP. Run Maven in normal mode. The official goal requires online mode, and `skipUpload` prevents transmission during assembly. The workflow checks the exact entries, checksums, signer identity, and disclosure rules, then compares the inspected SHA-256 with the bytes sent to the Portal. [Central Maven plugin](https://central.sonatype.org/publish/publish-portal-maven/#skipupload)
4. The official Publisher API receives the checked bundle as `USER_MANAGED`. The workflow records the deployment ID and checks validation status. After reviewing the deployment in the Portal, the maintainer decides whether to publish manually. An ambiguous timeout calls for checking existing deployments before retrying. [Central Publisher API](https://central.sonatype.org/publish/publish-portal-api/)
5. Resolve `0.1.0` from Central using a clean consumer repository and run representative architecture checks. Update installation status, public docs, and release notes once the artifact is available. If a published release requires correction, publish a new version.

## Compatibility policy

| Contract | What to verify |
| --- | --- |
| Source | Recompile consumer examples and packaged-consumer tests against the new public API |
| Binary | Compare the production JAR with the latest applicable public release |
| Behavioral | Preserve selector, dependency, violation, and composition semantics covered by regression tests |
| ArchUnit | Run consumer verification for every combination claimed in the compatibility documentation |
| Java | Keep producer bytecode at Java 21 and run the fixture against each supported runtime and consumer bytecode target |

The first published JAR establishes the binary baseline. After it is available from Central, add an opt-in `japicmp` comparison to release verification. Pin the tool, require a previous version explicitly, and fail for unintended public API breaks. `japicmp` fits a single Java JAR because it compares classes directly. Revapi is an alternative if the project later needs its extensible analysis or filter model. Keep the fixture and package-private support outside the public contract. [japicmp](https://siom79.github.io/japicmp/), [Revapi](https://revapi.org/revapi-site/main/index.html)
