# Changelog

All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.0.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

### Changed
- A Kuwait number without 965 gets a clear message: add 965 in front.

## [0.5.0] - 2027-01-01

### Changed
- One API call takes up to 500 numbers, before 200. A longer list is split into groups of 500.
- The list of error codes matches the API documentation: ERR005 and ERR034 are gone.

### Fixed
- Bug fixes.
## [0.4.0] - 2026-12-30

### Added
- `UNKNOWN_OUTCOME` result code: a send that got no clear answer is now reported as unknown, so that you can check your account before you send it again. A send is never repeated automatically after it.
- A `send()` to more than 200 numbers lists the failed batches, and an answer that cannot be read says so with its HTTP status.
- Optional client reference on `send()`, so that a repeated call does not send the same SMS twice. It works with up to 200 numbers per call; more is refused.
- `REFERENCE_REUSED` result code: a reference used again for a different message is refused and nothing is sent.

### Changed
- Message cleaning keeps text such as "1 < 2", and phone numbers with digits other than 0-9, Arabic or Persian are refused.

### Fixed
- Bug fixes.

## [0.3.1] - 2026-12-24

### Changed
- The client writes a log file only when you give it a path. If you want a log, use a full path outside any web folder. A path that you already set in `KWTSMS_LOG_FILE` stays in use. Delete any `kwtsms.log` that an older version left in your project folder.

## [0.3.0] - 2026-12-20

### Added
- Error codes ERR034, ERR035, ERR036, ERR037 (HTTPS required).
- KWTSMS_TEST_MODE also accepts true, yes and on (any case).

### Changed
- Breaking: credit values keep decimals: `SendResult.pointsCharged` is `Double?` (was `Int?`), `BulkSendResult.pointsCharged` is `Double` (was `Int`).
- Credit values use the exact decimal values when the API sends them.

### Fixed
- Bug fixes.

## [0.2.0] - 2026-11-06

### Added
- Client identifies itself with name and version; optional app name argument.

### Changed
- Package author and license holder are now kwtSMS.
- Bulk SMS example reads recipients from a file.

## [0.1.4] - 2026-03-14

### Added
- Integration tests in CI on release tags.
- Extra fields on bulk send results.
- README additions.

### Fixed
- Bug fixes.

## [0.1.3] - 2026-03-14

### Added
- Country-specific phone validation.
- Trunk prefix handling in phone normalization.
- Secret scanning workflow.

## [0.1.2] - 2026-03-06

### Added
- Ktor endpoint example.
- Production OTP example with database adapters, CAPTCHA verifiers and device attestation.

### Changed
- Examples renumbered.

## [0.1.1] - 2026-03-06

### Added
- README badges, Best Practices section and examples table.
- Android Google Play Integrity API guidance.

## [0.1.0] - 2026-03-06

Initial release of the `kwtsms` Kotlin client library.

### Added
- `KwtSMS` client with `verify()`, `balance()`, `send()`, `sendBulk()`, `validate()`, `senderIds()`, `coverage()`, `status()` and `deliveryReport()`
- Phone normalization and message cleaning
- Error code map with developer-friendly messages
- Zero dependencies
- JSONL logging
- Test suite
- README, examples, CONTRIBUTING and LICENSE

[Unreleased]: https://github.com/kwtsms/kwtsms-kotlin/compare/v0.2.0...HEAD
[0.2.0]: https://github.com/kwtsms/kwtsms-kotlin/compare/v0.1.4...v0.2.0
[0.1.4]: https://github.com/kwtsms/kwtsms-kotlin/compare/v0.1.3...v0.1.4
[0.1.3]: https://github.com/kwtsms/kwtsms-kotlin/compare/v0.1.2...v0.1.3
[0.1.2]: https://github.com/kwtsms/kwtsms-kotlin/compare/v0.1.1...v0.1.2
[0.1.1]: https://github.com/kwtsms/kwtsms-kotlin/compare/v0.1.0...v0.1.1
[0.1.0]: https://github.com/kwtsms/kwtsms-kotlin/releases/tag/v0.1.0
