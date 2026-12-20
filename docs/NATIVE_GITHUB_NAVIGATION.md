# Native GitHub navigation

The base is RC 4.2.125. This change does not modify OAuth, GitHub App installation
or billing. Explicit “open GitHub in browser” actions and third-party URLs are
still available. Exact GitHub URLs can also be opened through Android Share.

| Entry | Expected native route |
| --- | --- |
| Activity → commit / PR; Home recent commit with SHA | Commit detail / PR detail |
| Selective transfer and historical restore → created draft | Pull Request returned by GitHub |
| Mirror Manager → target, connected repository, draft, logs | Repository, PR and Actions |
| README/PR markdown and code search | Known GitHub links route inside the app |
| PR checks and repository jobs with GitHub run/job IDs | Run details and paged job log |
| Commit/PR file without patch | Authenticated file content at the revision; removed files use parent/merge-base |
| Large Unified/Split patch | “Показать ещё строки diff”, for all lines GitHub supplied |
| Release settings → release | Release detail and existing download UI |

Before merge, exercise Back, empty/missing GitHub data, private repository access
under two connected accounts, and an Actions log with insufficient permissions.
A changed account does not receive the prior repository's cached overview or
README. On access errors, stay native and ask the user to choose their account
rather than switching unattended. Explicit account changes reset the old stack.

Scope notes: GitHub supports many path/fragment formats. This change handles
standard routes, blob line anchors, and top-level PR comment/review anchors when
the item is loaded. PR inline diff anchors are not mapped. A provider's external
CI URL stays an explicit browser choice. Limits from GitHub and the app still
apply to patch data, binaries, log sizes, and media previews.
