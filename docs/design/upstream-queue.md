# The upstream-first patch queue

The fork is upstream (`leizhiyuan/rexpocket`, `master`) plus an ordered queue of small topics. Each
topic either goes upstream as its own pull request or stays here as a carry. When upstream merges
one, it leaves the queue. This replaces the two-big-PRs split (`tools/split/`, `pr-split.md`), which
is retired: it committed a built `tailnet.aar` and rebuilt `go.mod` by hand, and no longer matched
upstream's build.

## Branches

| Ref | What it is |
| --- | --- |
| `upstream/master` | the base: `git remote add upstream https://github.com/leizhiyuan/rexpocket.git` |
| `queue` | upstream plus every topic, in the order of the table below. CI runs on every push; once the release moves here, CI publishes from it |
| `topic/<name>` | one topic on its own, on `upstream/master`: the branch of its upstream pull request. Carries have none |
| `ccr-30ee0e05-w78lcg` | the old fork line, which CI published from until the switch (below) |
| `rollback-baseline-20261219` | tag: the old fork tip `fd1db16`, v0.1.4-preview.172, installed on the owner's phone before the queue |

Each topic's commits sit together in `queue`, and their subjects start with the topic's usual
conventional prefix (`fix(terminal): …`). The order and state of the topics is the table in
[Topics](#topics); keep it current in the same push that changes the queue.

## Rules for a topic

- One topic, one owner-visible behaviour (or one carry). Small: upstream's maintainer asked for
  separate, focused pull requests (PR #42).
- It builds and passes **alone**: on `upstream/master` for an upstreamable topic (that is its
  `topic/<name>` branch), and at its place in `queue`. The gate is upstream CI's:
  `./gradlew :core:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug`, plus
  `go test ./...` in `tailnet/` when it touches Go.
- Upstream's style: its file layout, naming, comments, tests; strings in `values`, `values-zh` and
  `values-zh-rTW`. Fork-only material (fork docs, workflows, signing) lives only in carries.
- At most three upstream pull requests open at once. Plain descriptions. PR #42 stays as it is.

## Weekly rebase

Once a week (and before any release switch):

```sh
git fetch upstream && git fetch origin
git switch queue && git pull --ff-only origin queue
git tag -f queue-before-rebase                    # local undo point

# 1. Topics upstream merged leave the queue. A squash-merge has a new patch, so git cannot
#    always tell: list the queue's topics against upstream's merged PRs and drop them by hand.
gh pr list -R leizhiyuan/rexpocket --author @me --state merged --limit 20
git rebase -i upstream/master                     # drop merged topics' commits, keep the order

# 2. Conflicts: resolve in the topic that conflicts, never in a later one. Then rebuild that
#    topic's own branch the same way: git rebase upstream/master topic/<name>.

# 3. Gate the tip, and each topic whose commits changed in step 2, at its own last commit. The
#    Robolectric screen tests in :app:testDebugUnitTest need a JDK 21 in JAVA_HOME_21_X64.
./gradlew --max-workers=4 :core:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
(cd tailnet && go test ./...)

# 4. Publish. CI must then be green on all the queue's workflows.
git push --force-with-lease origin queue
```

An open pull request's branch is rebased only when upstream asks for it or it no longer merges;
otherwise leave it, so review comments stay attached. A topic that upstream declined becomes a carry:
say so in the table and delete its `topic/<name>` branch.

Upstream's own changes come in with the rebase: read `git log queue-before-rebase..upstream/master`
for anything that overlaps a topic (a duplicate feature means the topic shrinks or goes; same name
is not enough, read the code).

## Releases

CI's `android-apk` workflow builds the phone APKs from the queue with the permanent key
(`signing.md`) and checks them. `versionCode` is 1000 + the workflow's run number, which `queue` and
`ccr-30ee0e05-w78lcg` share (same workflow file), so neither a rebase nor a branch change ever lowers
it. Until the switch below, only `ccr-30ee0e05-w78lcg` and stable tags publish; `queue` builds and
checks the same APKs without publishing.

**The switch** is one reviewed commit in the `fork-release` carry that changes the `release` job's
branch from `ccr-30ee0e05-w78lcg` to `queue`. It is made only when the queue has every owner-visible
behaviour of the old fork, CI is green on all five fork workflows (android-apk, device-test,
netbird-e2e, rex-integration, rex-real), and an in-place upgrade on the emulator from
`rollback-baseline-20261219`'s APKs keeps the hosts, keys, settings and the Netbird node identity.
After it, tau's `clients/rexpocket` gitlink follows `queue`.

**Rollback.** Android never installs a lower `versionCode` over a higher one, so a rollback is a
new build of the old tree, not the old APK. `ccr-30ee0e05-w78lcg` stays at the baseline and is never
rebased. To roll back: revert the switch commit on `queue` (so the queue stops publishing), then run
`gh workflow run android-apk.yml -R bauchdj/rexpocket --ref ccr-30ee0e05-w78lcg`; that run's number is
above every queue build's, so its preview installs over them. Before the switch there is nothing to
roll back: the phone only ever gets `ccr-30ee0e05-w78lcg` builds.

## Topics

| # | Topic | Class | Upstream PR | State |
| --- | --- | --- | --- | --- |
| 1 | `tailnet-seam`: the built-in node behind a backend interface | upstreamable refactor | not yet | in queue |
| 2 | `netbird-embedded`: Netbird as a second backend, `-Prexpocket.netbird=true` (on 1) | carry | no (#42 on hold) | in queue |
| 3 | `fork-release`: fork signing, versions, `optimized` build, updater on the fork's feed | carry | no | in queue |
| 4 | `test-harness`: ScriptedRex scenarios, JVM and device screen tests, translation parity, rex-integration | carry for now | later, in slices | in queue; one scenario `@Ignore`d (new tab from the phone, see the test) |
| 5 | `scroll-follow`: the pane follows bar keys and paste to the newest output | upstream | [#129](https://github.com/leizhiyuan/rexpocket/pull/129) | open |
| 6 | `app-lock`: optional app lock and screenshot block | upstreamable | not yet | in queue |
| 7 | `talkback`: TalkBack reads the pane line by line | upstreamable | not yet | in queue |
| 8 | `fn-panel`: Fn panel of desk keys and symbols; C-c tap/hold/hidden | upstream | [#130](https://github.com/leizhiyuan/rexpocket/pull/130) | open |
| 9 | `app-text-size`: app text size on the Themes page | upstreamable | not yet | in queue |
| 10 | `palette-ranking`: ranked palette search and keyboard control | upstreamable | not yet | in queue |
| 11 | `progress`: OSC 9;4 progress bar under the pane and on the tab's row | upstreamable | not yet | in queue |
| 12 | `find`: find in a pane's scrollback | upstreamable | not yet | in queue |
| 13 | `share-output`: copy or share the pane's whole output | upstreamable | not yet | in queue |
| 14 | `multi-host`: connections in the process, per-host background, away backoff (on 2) | carry for now | no | in queue |
| 15 | `netbird-ci`: the Netbird APK in android-apk, the Netbird e2e workflow | carry | no | in queue |
| 16 | `readme`: macOS PATH note for SSH hosts (`up/readme-macos-ssh-path`) | upstream | [#128](https://github.com/leizhiyuan/rexpocket/pull/128) | open |
| 17 | `insert-path`: browse the host's folders and type a path at the cursor | upstreamable | not yet | in queue |
| 18 | `tab-text-size`: per-tab text size, Text size row, default for new tabs | upstreamable | not yet | in queue |
| 19 | `closed-panes`: a closed pane stays on screen as a note with why it closed | upstreamable | not yet | in queue |
| 20 | `gestures-fullscreen`: configurable tap, double tap and long press; full screen | upstreamable | not yet | in queue |
| 21 | `keybar-arrange`: arrange the key bar and add key groups (on 8) | upstreamable | not yet | in queue |
| 22 | `ssh-hosts`: generate a key in the host dialog; secrets the keystore cannot open are kept | upstreamable | not yet | in queue |
| 23 | `connection-test`: test a host step by step from the host dialog (on 22) | upstreamable | not yet | in queue |
| 24 | `host-import`: `rexpocket://add` links; import and export `rexpocket-hosts/1` (on 22) | upstreamable | not yet | in queue |
| 25 | `activity-core`: Rex Activity status model, seen marks, status sweep (on 14) | carry for now | no | in queue |
| 26 | `activity-home`: Activity, Needs you and Working on the home (on 25) | carry for now | no | in queue |
| 27 | `alerts-core`: one notification per pane, kinds, channels, Reply, Interrupt (on 26) | carry for now | no | in queue |
| 28 | `alerts-settings`: Background and notifications page, checklist, Mute tab (on 27) | carry for now | no | in queue |
| 29 | `rex-open`: open what `rex open` sends from the desk (on 14) | carry for now | no | in queue |
| 30 | `share-into`: share text and files from other apps into a pane (on 14) | carry for now | no | in queue |
| 31 | `tailnet-status`: where the node is, the Devices sheet, why a host cannot be reached (on 26) | carry for now | no | in queue |
| 32 | `approvals`: Approve and Deny, quick replies and a prompt composer (on 28) | carry for now | no | in queue |
| 33 | `home-manage`: launch templates, move sessions and tabs, manage them from the home (on 32) | carry for now | no | in queue |
| 34 | `widget-tiles`: home screen widget and Quick Settings tiles, hosts only (on 28) | carry for now | no | in queue |
| 35 | `tailnet-controls`: when the tailnet runs, per-tailnet background policy, the watchdog (on 31) | carry for now | no | in queue |
| 36 | queue glue: commits that join topics that were made apart (the app lock gates `rex open`; the key bar keeps key names it cannot draw and has Insert path and Full screen keys; what the topics need of each other to build and test in one tree) | carry | no | in queue |
| 37 | `desk-shortcuts`: app shortcuts on a desk keyboard, the help sheet and Android's Meta+/ list (on the pin) | carry for now | no | in queue |
| 38 | `ssh-addresses`: a host's other addresses, tried in order when its own cannot be reached (on the pin) | carry for now | no | in queue |
| 39 | queue glue for the topics on the pin: what they need of the topics after it | carry | no | in queue |
| 40 | `settings-backup`: export and import settings as `rexpocket-settings/1`, the fork's format (on the pin) | carry for now | no | in queue |
| 41 | `terminal-colours`: the terminal's colours apart from the app's theme, `terminal_colors` (on the pin) | carry for now | no | in queue |
| 42 | `a11y-fields`: text fields named for TalkBack, fitted keyboards, Enter saves (on the pin) | upstreamable after the pin | no | in queue |
| 43 | queue glue: the settings backup carries the terminal colours setting | carry | no | in queue |
| 44 | `perf`: stream resume and backlog, the size loop, faster start, pings and network moves (on the pin) | carry for now | no | in queue |
| 45 | `guided-help`: Help with search, Show me, and a five-step tour (on the pin) | carry for now | no | in queue |
| 46 | `netbird-addon`: Netbird in the add-on app for the default build, over AIDL (on the pin) | carry | no | in queue |
| 47 | `tailnet-accounts`: several accounts per tailnet, and the tailnet's Quick Settings tile (on 35) | carry for now | no | in queue |
| 48 | queue glue: one set of Quick Settings tiles for hosts, background alerts and the tailnet | carry | no | in queue |
| 49 | queue glue: the network pass's tests dial through other addresses; the add-on's node answers the dial-error question | carry | no | in queue |
| 50 | `netbird-accounts`: several accounts on Netbird and in its add-on; tailnet node identities sealed in the settings backup (on the second pin) | carry | no | in queue |
| 51 | `ci-workflows`: the device-test, rex-real and upgrade-test workflows, the real-Rex and device tests, 3-day retention for signed APKs of unreleased code (on the pin) | carry | no | in queue |
| 52 | `rex-ownership`: a reconnect Rex resumes (no close frame), and the pane Rex hands the phone is kept (on the second pin) | upstreamable after the pin | no | in queue |
| 53 | queue glue: the other-addresses rules test named apart from the screen test; the real-Rex cases the ownership fixes close run again (one scripted twin set aside: ScriptedRex does not model it, a real Rex passes it); the text-field tests renamed so the device build can dex them | carry | no | in queue |
| 54 | `term-tests`: the terminal screen tests (arrange keys, controls, menu, full screen, progress, text size, palette, share, large font; device key bar and keyboard tests), and the fork's row layout for a sheet's group (on the pin) | carry | no | in queue |
| 55 | queue glue: one `onRobolectric` for the screen tests; the terminal screen split into smaller composables so a debug build passes ART's verifier | carry | no | in queue |
| 56 | this document | carry | no | in queue |

A stacked topic ("on N") is built on that topic's branch, not on `upstream/master`; its pull
request waits for the one under it. A topic that needs many queue topics at once is built on a
pinned queue commit and is picked after the glue: `base/queue-1219` (the queue up to row 36's
glue) or `base/queue-1220` (the queue up to row 49). It carries until the topics under it land
upstream.

**The upgrade check.** Before the release moves, `upgrade-test` runs on the queue's head:
`gh workflow run upgrade-test.yml -R bauchdj/rexpocket --ref queue -f apk_run=<android-apk run>`.
It installs the release that phones have, saves a host, installs the queue's APK (the android-apk
run's, signed there) over it, and checks the host survived. It holds no secret.

Fork behaviours still missing, each found by a ported test that is set aside with its reason:
sheet rows that wrap a long label at large font sizes (fork `c4ede2ce`, `378b3fdf`; five
`LargeFontTest` cases).
The inventory with the detail per topic is in tau,
`spikes/d1-component-probes/rexpocket-inventory/`.
