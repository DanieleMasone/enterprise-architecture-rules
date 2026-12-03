# Security policy

## Reporting a vulnerability

Use the public repository's private vulnerability reporting form once the feature is enabled. Include the affected version, a minimal synthetic example, and the expected and observed behavior. Keep credentials, private source, and environment configuration out of the report. [Private vulnerability report](https://github.com/DanieleMasone/enterprise-architecture-rules/security/advisories/new)

## Supported versions

Version `0.1.0` is prepared as the first supported release. Maven Central publication is pending. Until publication, the maintainer reviews reports against the current development branch.

## Release integrity

The release workflow verifies the exact signed bundle and submits it to the Central Portal for manual review. Signing and Portal credentials belong in the protected release environment. See the [release process](docs/release.md).
