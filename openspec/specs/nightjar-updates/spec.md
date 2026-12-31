# nightjar-updates Specification

## Purpose

How this repository follows new versions of Nightjar.

## Requirements

### Requirement: A look each day
A workflow SHALL look once a day for a new stable release of `RamazanKara/nightjar`. If the patches fit and all tests pass, it SHALL raise the last number of the version, commit, tag and start a pre-release with the note "Not tested in a car". Otherwise it SHALL keep one open issue.

#### Scenario: Nothing new
- **WHEN** the newest stable release is the version in `ci/nightjar.version`
- **THEN** the run ends without an error and writes nothing

#### Scenario: A conflict or a failed test
- **WHEN** a patch does not fit or a test fails
- **THEN** there is no commit, tag or release, and the issue tells it

### Requirement: Only stable releases
`ci/update.sh` SHALL take only a published stable release and SHALL record its commit.

#### Scenario: A release candidate
- **WHEN** a person gives the tag of a candidate
- **THEN** the script fails before it gets the source

### Requirement: No secret for the foreign code
A job that runs code of Nightjar SHALL have no secret and no write permission. The job that has the key SHALL only sign and publish.

#### Scenario: A release
- **WHEN** a tag `v<version>` is pushed
- **THEN** the build job has no key, and the release job checks the certificate against `ci/signing.sha256`
