# Module instructions

## Maintenance entry point

- Open this repository as the Codex project root. Read the parent workspace instructions and the shared Android instructions below before Android work. Use the repository's checked-in Gradle Wrapper from the root.
- On a maintainer machine, read `.local/handoff/README.md` if present. It points to private continuity notes, verification evidence and known limitations. Treat dated records as snapshots. Verify the current checkout with `git rev-parse --show-toplevel`, `git status --short --branch -uall` and `git log -1 --oneline`. Preserve both tracked edits and new files. Other worktrees may contain historical experiments.
- Keep machine paths, device identifiers, conversations, firmware and test artifacts in ignored local storage. Keep this file portable. When handing off maintenance, refresh the local notes with the active base, outstanding work and checks performed.
- If this checkout has a `.codegraph/` index, consult CodeGraph first for code navigation. Otherwise use the project files directly.

## Workspace and safety

- If the parent workspace contains `AGENTS.md`, read and follow it. Before Android work, read the shared Android instructions from `CODEX_ANDROID_ROOT/AGENTS.md` when configured, or from `../../codex-android/AGENTS.md` when that local environment exists. A configured but missing environment is an error; do not silently replace it.
- This is an independent Git repository. Keep all edits, tests, reports and generated files here. Source integrations are authorized; do not modify the source modules.
- Public behavior and publication boundaries are described in `README.md`, `docs/PUBLISHING.md` and `docs/PRIVACY.md`. Historical device notes under `docs/` are private and ignored; do not force-add them.
- Do not commit, push or change device state without explicit authorization for that operation.
- Use the checked-in Wrapper and shared environment; run offline first. Target ColorOS 16 / Android 16 and ColorOS 17 / Android 17; preserve original native rendering, authentication and single PIN attempt guarantees. Keep firmware-specific adapters capability-checked and retain the older interface path.
- Credentials, signing material and device captures belong only in ignored module-specific locations. Never print PINs or signing secrets. Never share the old modules' credential storage or keystore aliases.
- Run `scripts/Audit-Publish.ps1` before staging or publishing. It checks candidate Git files without staging them. Author name Howard and the existing package namespaces are deliberately public; device identifiers, private paths, credentials and diagnostic captures are not.

## Development and verification

- Use `app/src/main/resources/META-INF/xposed/java_init.list` to locate module entry points. Check `SettingsCatalog`, the standalone and embedded settings UIs, backup and restore, diagnostics and scope requirements when changing user-facing behavior. See `docs/NOTIFICATION_CLOUD.md` for notification conversion and `docs/MIGRATION.md` for package migration.
- Resolve SystemUI and plugin capabilities separately. Check actual signatures and enum meanings across supported layouts. Preserve the native path on unsupported firmware. Distinguish static matching, installed hooks and observed behavior in diagnostics and user reports.
- Select checks that cover the change. Common offline checks are `./gradlew :app:testDebugUnitTest :app:lintDebug --offline` or the equivalent `gradlew.bat` command on Windows. Check the exit status and reports. Keep local test packages separate from published downloads.
- Device permissions are scoped to the approved actions and device. Follow the shared device rules for each new test. Record temporary changes, restore them as agreed, and never infer device approval from a historical handoff.

## Release approval workflow

- Follow the workspace release rules, including the `release-notes` skill for drafting, reviewing or publishing release notes and the required approval of the complete text, channel and destinations.

- Feature additions, bug fixes and refactors default to implementation, appropriate checks and acceptance verification. Completing that work, building an APK or receiving permission to install/test it does not authorize a public release.
- After acceptance is complete, summarize the changes and verification results, state the proposed version, release channel (stable or prerelease) and destination repositories, and ask the user whether to publish this update. Wait for an explicit answer; silence or acceptance of the feature is not release approval.
- Without approval for this update, do not automatically create a new public version, increment versions solely for publication, create/push release tags, create draft/prerelease/stable Releases, upload/replace public APK assets, or change an existing release's channel/Latest status. Do not push changes that would trigger automatic publication. Local test builds remain separate from public releases, and device operations still require their own applicable authorization.
- Approval applies only to the confirmed update/version and destinations. A previous instruction to publish a version is not standing authorization to publish later changes. If the user has already explicitly authorized publication of this same update, proceed within that scope without asking again.
- Once approved, follow `docs/PUBLISHING.md`: verify the version, signature, privacy audit and release artifacts; publish only to the agreed repositories. Keep source code in the author's repository and documentation/downloads in the LSPosed module repository. Verify the public download and checksum, and distinguish successful publication from later website/index visibility.
