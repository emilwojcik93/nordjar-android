# nightjar-updates Specification

## Purpose

How this repository follows new versions of Nightjar.

## Requirements

### Requirement: A look each day
A workflow SHALL look once a day for a new stable release of `RamazanKara/nightjar`. If our changes fit and all tests pass, it SHALL raise the last number of the version, commit, tag and start a pre-release with the note "Not tested in a car". Otherwise it SHALL keep one open issue.

#### Scenario: Nothing new
- **WHEN** the newest stable release is the version in `ci/nightjar.version`
- **THEN** the run ends without an error and writes nothing

#### Scenario: A conflict or a failed test
- **WHEN** a hook without `lose` or a file does not fit, or a test fails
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

### Requirement: Changes without line patches
The repository SHALL change Nightjar with three means only: the build system, steps that find pictures and the name by a pattern, and hooks that name a place by code. `ci/apply.sh` SHALL do all changes that need no Gradle.

#### Scenario: A new picture of Nightjar
- **WHEN** a release has a new picture with "nightjar", "atv_banner" or "ic_launcher" in its name
- **THEN** the app has our picture in its place

### Requirement: Less in place of nothing
A feature with `lose` SHALL NOT stop a release. The notes of the pre-release SHALL name it and say what is missing.

#### Scenario: A comfort feature does not fit
- **WHEN** a hook with `lose` does not fit a new release
- **THEN** the pre-release comes out, and its tests of that feature are skipped

### Requirement: Early sign
The daily run SHALL try the changes on the main branch of Nightjar. A misfit there SHALL give a warning and SHALL NOT fail the run.

#### Scenario: The main branch changed a function
- **WHEN** a hook does not fit the main branch
- **THEN** the summary of the run names it, and no issue opens

### Requirement: Proof on many releases
`ci/history.sh` SHALL try the changes on releases of Nightjar without a build and SHALL print one line for each.

#### Scenario: Two releases
- **WHEN** a person gives two tags
- **THEN** there are two lines, each with the features that fit, are left out and do not fit

### Requirement: Notes
A check that needs a person but does not stop a build SHALL write a note into the report. The notes of the pre-release SHALL list each note.

#### Scenario: A new place reads the phone model
- **WHEN** a file of Nightjar that is not known reads the model of the phone
- **THEN** that place gets the name of this app, and the report and the release notes name the file

### Requirement: Compile many releases
A workflow that a person starts SHALL try the changes on the newest releases and the main branch, compile the Java code of each, and write one table. Its jobs SHALL have no secret and no write permission.

#### Scenario: A hook goes in but the code does not compile
- **WHEN** the compiler reports an error
- **THEN** the table says that this release does not compile
