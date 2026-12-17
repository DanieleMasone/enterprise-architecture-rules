# Security policy

## Reporting a vulnerability

Use the public repository's private vulnerability reporting form once the feature is enabled. Include the affected version, a minimal synthetic example, and the expected and observed behavior. Keep credentials, private source, and environment configuration out of the report. [Private vulnerability report](https://github.com/DanieleMasone/enterprise-architecture-rules/security/advisories/new)

## Supported versions

The maintainer supports [version 0.1.0 on Maven Central](https://central.sonatype.com/artifact/io.github.danielemasone/enterprise-architecture-rules/0.1.0). Version 1.0.0 is an unpublished candidate. Include the exact dependency version or candidate commit when reporting an issue.

## Release integrity

The release workflow verifies the exact signed bundle and submits it to the Central Portal for manual review. Signing and Portal credentials belong in the protected release environment. See the [release process](docs/release.md).
