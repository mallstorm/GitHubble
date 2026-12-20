# GitHubble UI language packs

These version-1 JSON files are served from this repository over HTTPS and are **not packaged in the Android APK**. Russian and English are built in. The preview Debug APK reads this topic branch; the release APK reads `main`. No GitHub token is sent to the public translation source.

Use `strings.tsv` as the contract for this initial set of labels. It covers common navigation, Settings categories, frequently used controls and the language picker. It does not cover every screen, dynamic GitHub data, agent output or all UI strings hard-coded in the older Android client. On unconverted screens the existing copy remains visible. Arabic text is provided; full RTL mirroring is not covered.

- To add a locale, add `<tag>.json` with the same keys, `schema: 1` and the matching BCP 47 tag. Entries are plain UTF-8 strings, not HTML or prompts.
- To regenerate the catalogue after editing packs, run `python3 locales/verify.py --update`. Run `python3 locales/verify.py` to validate without writing.
- This format uses an HTTPS repository origin and SHA-256 length/digest checks, not a separately signed translation feed. Publish complete packs and their manifest in one commit. The catalogue and each pack are written atomically. Refresh does not remove locally saved packs; switching to an installed pack does not require a network request.
- To extend the string contract in a later app version, keep the core keys compatible or introduce a separate versioned catalogue rather than invalidating packs already cached on a phone.
