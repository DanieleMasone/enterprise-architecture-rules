# Changelog

## Unreleased · planned 0.1.0

- Provide strict package presence, forbidden package dependencies, scoped allowlists, and domain independence for ArchUnit tests.
- Add named layer directions, module API visibility and permissions, and native cycle checks for package groups and modules.
- Preserve native dependency evidence, including dependencies from package annotations. Preserve the native report when cycle detection reaches its configured limit and reject limits that could suppress all cycle findings.
- Verify the assembled JAR through a two-module Maven consumer. Generate public Javadoc, sources and Javadoc JARs, and JaCoCo reports.
- Prepare the documentation site, Java 21 and 25 CI, Java, Actions, and Python CodeQL analysis, and a reviewed Maven Central submission workflow.
- Recognize the standard Temurin assembly exception and additional license information in the Javadoc archive audit. Validate generated resource paths and report rejected paths by fingerprint.
- Check Pages paths with exact filename casing and report Maven Wrapper and ambiguous Central Portal failures with redacted diagnostics.
