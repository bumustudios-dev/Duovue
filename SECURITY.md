# Security policy

## Reporting a vulnerability

Please report security problems privately, through either of these:

1. GitHub private vulnerability reporting on this repository: Security > Report a vulnerability.
2. Email bumustudios@gmail.com with `SECURITY Duovue` in the subject.

Include the app version (Settings > About), the phone and Android version, what an attacker could gain, and steps to reproduce. Please do not open a public issue for a vulnerability and do not publish details before a fixed version is out.

## What to expect

- An answer within 7 days.
- A fixed version on Google Play, in this repository's Releases and through F-Droid's next build, and a note in CHANGELOG.md. We credit reporters who want to be named.

## Scope

Duovue has no network permission and no server. Relevant reports are, for example: another app reading Duovue's files or settings through an exported component, the FileProvider sharing more than the file the user chose, a crash that can be triggered from outside the app, or a Play purchase check that can be bypassed without root.

## Supported versions

Only the latest release gets fixes.
