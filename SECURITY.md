# Security policy

## Reporting a vulnerability

Once the public repository is provisioned and private vulnerability reporting is enabled, send a private report through GitHub. Include the affected version, a minimal synthetic example, and the expected and observed behavior. Keep credentials, private source, and environment configuration out of the report. [Private vulnerability reporting after provisioning](https://github.com/DanieleMasone/enterprise-architecture-rules/security/advisories/new)

## Supported versions

The library is in pre-release development. The planned first supported Maven Central version is 0.1.0. The maintainer reviews reports against the current development branch and will document supported release lines here after publication.

## Release integrity

The release workflow verifies the exact signed bundle and submits it to the Central Portal for manual review. Signing and Portal credentials belong in the protected release environment. See the [release process](docs/release.md).
