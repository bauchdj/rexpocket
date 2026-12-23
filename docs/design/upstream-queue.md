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
| `queue` | upstream plus every topic, in the order of the table below. CI runs on every push and never publishes; promote.yml publishes a tested android-apk run of it ([Releases](#releases)) |
| `topic/<name>` | one topic on its own, on `upstream/master`: the branch of its upstream pull request. Carries have none |
| `ccr-30ee0e05-w78lcg` | the old fork line, which CI published from until the switch (below); kept for a rollback |
| `rollback-baseline-20261219` | tag: the old fork tip `fd1db16`, v0.1.4-preview.172, installed on the owner's phone before the queue |

Each topic's commits sit together in `queue`, and their subjects start with the topic's usual
conventional prefix (`fix(terminal): …`). The order and state of the topics is the table in
[Topics](#topics); keep it current in the same push that changes the queue.

## Rules for a topic

- One topic, one owner-visible behaviour (or one carry). Small: upstream's maintainer asked for
  separate, focused pull requests (PR #42).
- It builds and passes **alone**: on `upstream/master` for an upstreamable topic (that is its
  `topic/<name>` branch), and at its place in `queue`. The gate is upstream CI's `ci.yml` (`:core:test
  :app:testDebugUnitTest :app:lintDebug :app:assembleDebug`, and `go test ./...` in `tailnet/` when it
  touches Go), run on GitHub Actions: `gh workflow run ci.yml -R bauchdj/rexpocket --ref topic/<name>`.
  Gradle, builds, tests and emulators never run on a workstation.
- Upstream's style: its file layout, naming, comments, tests; strings in `values`, `values-zh` and
  `values-zh-rTW`. Fork-only material (fork docs, workflows, signing) lives only in carries.
- At most three upstream pull requests open at once. Plain descriptions. PR #42 stays as it is.

## Weekly rebase

Once a week (and before any release switch). Everything that builds or tests runs on GitHub
Actions; the workstation only moves refs.

```sh
R=bauchdj/rexpocket
git fetch upstream && git fetch origin
git switch queue && git pull --ff-only origin queue
git tag -f queue-before-rebase                    # local undo point

# 1. Topics upstream merged leave the queue. A squash-merge has a new patch, so git cannot
#    always tell: list the queue's topics against upstream's merged PRs and drop them by hand.
gh pr list -R leizhiyuan/rexpocket --author @me --state merged --limit 20
git rebase -i upstream/master                     # drop merged topics' commits, keep the order

# 2. Conflicts: resolve in the topic that conflicts, never in a later one. Then rebuild that
#    topic's own branch on its base the same way (upstream/master, or the pin or topic the table
#    names): git rebase <base> topic/<name>.

# 3. Push the result to a trial branch, not to queue, and run every workflow on it. Each run
#    uses the trial branch's own workflow files.
T=trial/rebase-$(date +%Y%m%d)
git push origin HEAD:refs/heads/$T
for wf in ci android-apk device-test netbird-e2e rex-integration rex-real; do
  gh workflow run $wf.yml -R $R --ref $T
done
gh run list -R $R --branch $T --limit 6           # note the run IDs; gh run watch <id> -R $R
#    A topic whose commits changed in step 2 also gets CI on its own branch:
gh workflow run ci.yml -R $R --ref topic/<name>
#    A failure: gh run view <id> -R $R --log-failed, fix it in its topic (step 2), push again.
#    A test that fails once and passes on a rerun is a flake: note it with its run ID and fix it
#    in the topic that owns the test; never pass a push on a silent rerun.

# 4. The in-place upgrade from the installed release, with the trial's own APKs: the
#    android-apk run from step 3 (its rexpocket-apks artifact).
gh workflow run upgrade-test.yml -R $R --ref $T -f apk_run=<android-apk run id>

# 5. Publish once every run of steps 3 and 4 is green: the trial becomes the queue (that push
#    runs the workflows again, on queue), and the trial branch goes.
git push --force-with-lease=queue:origin/queue origin $T:queue
git push origin --delete $T
```

An open pull request's branch is rebased only when upstream asks for it or it no longer merges;
otherwise leave it, so review comments stay attached. A topic that upstream declined becomes a carry:
say so in the table and delete its `topic/<name>` branch.

Upstream's own changes come in with the rebase: read `git log queue-before-rebase..upstream/master`
for anything that overlaps a topic (a duplicate feature means the topic shrinks or goes; same name
is not enough, read the code).

**This publication.** `origin/queue` is replaced only after CI, android-apk, device-test (API 30,
API 34 and API 34 minified), netbird-e2e, rex-integration, rex-real and all three upgrade-test jobs
(from the release phones have, `v0.1.4-preview.205`) pass on one head. The expected old queue is
`2abdd068d12bd0eb0e17fd93f858fdf0efaacbb6`; publish with
`git push --force-with-lease=queue:2abdd068d12bd0eb0e17fd93f858fdf0efaacbb6 origin HEAD:queue`.
A changed lease is a stop, not permission to overwrite another change. A push to `queue` publishes
nothing; the promotion and tau's gitlink are tau's to move, after one review of the switch proposal.

## Releases

CI's `android-apk` workflow builds the phone APKs from the queue with the permanent key
(`signing.md`) and checks them. A build is named `<upstream versionName>-pocket.<run>`
(`0.3.10-pocket.N`), read from upstream's own `versionName` line, which the rebase keeps current;
`versionCode` is 1000 + the workflow's run number, which `queue` and `ccr-30ee0e05-w78lcg` share
(same workflow name), so neither a rebase nor a branch change ever lowers it. Every `-pocket.N`
ranks above the old line's `0.1.4-preview.N` in the updater, and every fork build is a pre-release.
Pushes publish nothing, on `queue` or anywhere else in the queue line: the weekly rebase's
force-push builds and checks, as every push does.

**Promotion.** A release is one explicit dispatch of `promote.yml` that names one android-apk run of
`queue`:
`gh workflow run promote.yml -R bauchdj/rexpocket --ref queue -f apk_run=<id>` checks only
(`dry_run` defaults to true); `-f dry_run=false` publishes. It refuses, and its job summary names
every missing or failed check, unless CI, device-test, netbird-e2e, rex-integration and rex-real
passed on that run's very commit (any branch, push or dispatch), an upgrade-test of that very run
passed from the newest published release (the upgrade check below), and the run's own APKs are
still there, signed by the permanent key, with the run's version. It then publishes those APKs as
they are, nothing rebuilt, as the pre-release `v<versionName>` tagged at the run's commit
(`signing.md`, "What CI publishes"). The first promotion is the switch: the queue's release ranks
above the old line's in the updater. After it, tau's `clients/rexpocket` gitlink follows `queue` at
promoted builds, whose tags are never deleted.

**Rollback.** Android never installs a lower `versionCode` over a higher one, so a rollback is a
new build of the old tree, not the old APK. `ccr-30ee0e05-w78lcg` stays where it is and is never
rebased; its own workflow file still publishes from it. To roll back: promote nothing more, delete
the `-pocket.N` releases (`gh release delete <tag> --yes`, tags kept) so the old line's updater is
not offered them again, then run `gh workflow run android-apk.yml -R bauchdj/rexpocket --ref
ccr-30ee0e05-w78lcg`. That run's `versionCode` is above every queue build's, so Android installs
it over them in place, but its name `0.1.4-preview.M` ranks below `0.3.10-pocket.N`, so the
running queue build's updater does not offer it: it is installed by hand from the release page
(or `adb install -r`). Before the first promotion there is nothing to roll back: the phone only
ever gets `ccr-30ee0e05-w78lcg` builds.

## Topics

| # | Topic | Class | Upstream PR | State |
| --- | --- | --- | --- | --- |
| 1 | `tailnet-seam`: the built-in node behind a backend interface | upstreamable refactor | not yet | in queue |
| 2 | `netbird-embedded`: Netbird as a second backend, `-Prexpocket.netbird=true` (on 1) | carry | no (#42 on hold) | in queue |
| 3 | `fork-release`: fork signing, versions, `optimized` build, updater on the fork's feed | carry | no | in queue |
| 4 | `test-harness`: ScriptedRex scenarios, JVM and device screen tests, translation parity, rex-integration | carry for now | later, in slices | in queue |
| 5 | `scroll-follow`: the pane follows bar keys and paste to the newest output | upstream | [#129](https://github.com/leizhiyuan/rexpocket/pull/129) | merged upstream #129; left the queue |
| 6 | `app-lock`: optional app lock and screenshot block | upstreamable | not yet | in queue |
| 7 | `talkback`: TalkBack reads the pane line by line | upstreamable | not yet | in queue |
| 8 | `fn-panel`: Fn panel of desk keys and symbols; C-c tap/hold/hidden | upstream | [#130](https://github.com/leizhiyuan/rexpocket/pull/130), review fixes [#131](https://github.com/leizhiyuan/rexpocket/pull/131) | merged upstream #130 and #131; left the queue |
| 9 | `app-text-size`: app text size on the Themes page | upstreamable | not yet | in queue |
| 10 | `palette-ranking`: ranked palette search and keyboard control | upstreamable | not yet | in queue |
| 11 | `progress`: OSC 9;4 progress bar under the pane and on the tab's row | upstreamable | not yet | in queue |
| 12 | `find`: find in a pane's scrollback | upstreamable | not yet | in queue |
| 13 | `share-output`: copy or share the pane's whole output | upstreamable | not yet | in queue |
| 14 | `multi-host`: connections in the process, per-host background, away backoff (on 2) | carry for now | no | in queue |
| 15 | `netbird-ci`: the Netbird APK in android-apk, the Netbird e2e workflow | carry | no | in queue |
| 16 | `readme`: macOS PATH note for SSH hosts (`up/readme-macos-ssh-path`) | upstream | [#128](https://github.com/leizhiyuan/rexpocket/pull/128) | merged upstream #128; left the queue |
| 17 | `insert-path`: browse the host's folders and type a path at the cursor | upstreamable | not yet | in queue |
| 18 | `tab-text-size`: per-tab text size, Text size row, default for new tabs | upstreamable | not yet | in queue |
| 19 | `closed-panes`: a closed pane stays on screen as a note with why it closed | upstreamable | not yet | in queue |
| 20 | `gestures-fullscreen`: configurable tap, double tap and long press; full screen | upstreamable | not yet | in queue |
| 20a | `keyboard-core`: the desk keys, the key row's meta state and the C-c choice (`DeskKey`, `metaState`, `CtrlCKey`) in `core`, where upstream's Fn panel (#130) has them in the app; what `keybar-arrange` needs to hold desk keys in a layout that core tests | upstreamable with `keybar-arrange` | not yet | in queue |
| 21 | `keybar-arrange`: arrange the key bar and add key groups; the Fn key is its "fn" group, so the Fn panel upstream merged is replaced by it, and the group panel narrows to the window as #131 made the Fn panel (on 20a) | upstreamable | not yet | in queue |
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
| 53 | queue glue: the other-addresses rules test named apart from the screen test; the real-Rex cases the ownership fixes close run again (the scripted twin of one runs again in row 58); the text-field tests renamed so the device build can dex them | carry | no | in queue |
| 54 | `term-tests`: the terminal screen tests (arrange keys, controls, menu, full screen, progress, text size, palette, share, large font; device key bar and keyboard tests), and the fork's row layout for a sheet's group (on the pin) | carry | no | in queue |
| 55 | queue glue: one `onRobolectric` for the screen tests; the terminal screen split into smaller composables so a debug build passes ART's verifier | carry | no | in queue |
| 56 | `backup-policy`: no Android cloud backup or device transfer of the app's data or the Netbird add-on's (the node keys, hosts and Keystore-wrapped secrets stay on the phone; hosts and settings move with the app's own export) (on the second pin) | carry; upstream gets a narrower pull request later | no | in queue |
| 57 | fixes to earlier topics, appended here and on each topic's own branch: `test-harness` ScriptedRex answers `session.list_blocks`; `rex-ownership` a new tab's pane stays the phone's while the pane before it is still being taken; `tailnet-status`, `tailnet-controls`, `tailnet-accounts` tests wait for the node's first state and its own start; `netbird-accounts` an unlock's answer goes only to the preview it was asked for, and removing the first account deletes its registration (add-on revision 4); `ci-workflows` the failing host's Retry now and the take-over notice checks run, and the upgrade check seeds an SSH key and a Netbird identity | as their topics | no | in queue |
| 58 | queue glue: the scripted twin of the desk-closes-the-shown-tab scenario runs again | carry | no | in queue |
| 59 | fix in `rex-ownership`'s area, appended here and on its branch: a connection closing under a call that was just answered still ends, so the session reconnects (the outage flake in the known flakes below) | as its topic | no | in queue |
| 60 | `large-font-wrap`: sheet rows wrap a long label at large font sizes and rows that open a page end in a chevron; the first-run home offers SSH, a tailnet and the local network; Add SSH host starts from `ssh://`; the palette's take-over command has its own icons; the update sheet says when it last found the app up to date (the five `LargeFontTest` cases run again; the first-run test reads the clipboard in the background, as the release's does) | carry for now | no | in queue |
| 61 | queue glue: an address's route carries the tailnet's SOCKS port and the add-on's dialer (`RouteVia`), so a host with other addresses on the Netbird add-on connects | carry | no | in queue |
| 62 | queue glue: a tab's progress bar is a background notification again when Notifications › Progress is on (`tabsWithProgress`, `Alerts.progress`) | carry | no | in queue |
| 63 | queue glue: a `rexpocket-hosts/1` list carries a host's other addresses, Try other addresses and tailnet account through the parser, the plan, the import and the export | carry | no | in queue |
| 64 | fix in `ci-workflows`, appended here and on its branch: the failing host's Retry now check clicks once while Rex still refuses, and a failed click fails the test | carry | no | in queue |
| 65 | queue glue: the settings backup carries quick replies, launch templates, each tailnet account's choices and join setup, the Quick Settings tiles, and the hosts' other addresses and account bindings, on export and on import of a release backup (`settings-backup`'s reduced snapshot is no longer the queue's) | carry | no | in queue |
| 66 | this document | carry | no | in queue |
| 67 | fix in `ci-workflows`: an old-build upgrade never accepts input through an ANR; only Pixel Launcher's unrelated dialog is closed, unresolved or app ANRs fail, and the launcher is stopped before first opening the old app; dialog fixtures run in CI | carry | no | in queue |
| 68 | queue regression coverage: a refused primary reaches a real Rex handshake through the add-on alternate's zero-proxy dialer; applying queue and release settings snapshots restores and re-exports every carried part, including persisted active account and per-account policy | carry | no | in queue |
| 69 | `keyboard-rows`: a full-screen program gets the rows the keyboard leaves, with its first line and cursor in view; a shell keeps its grid and its cursor in view; keyboard intent survives pane, tab and window changes; a held grid is held from the first layout that has the keyboard (the 50-to-28 rows race below) | carry for now | not yet | in queue |
| 70 | queue glue: the keyboard-row device tests on the queue's harness (`KeyboardRowsTest` and `KeyboardShiftTest` registered in device-test, the launcher stopped before each class, a 4-core 4 GB AVD; ScriptedRex records pane sizes; the debug manifest resizes for the keyboard), the hotfix's one-turn viewport read, and a real pane's grid held by a layout with the keyboard | carry | no | in queue |
| 71 | fix in `fork-release`: builds are named `<upstream versionName>-pocket.<run>`, every fork build is a pre-release (no stable tag path), the prune keeps the ten newest of both lines and never deletes a tag | carry | no | in queue |
| 72 | fix in `ci-workflows`: upgrade-test's `old_tag` defaults to the newest published release, and the netbird-x86_64 job builds its new side from the android-apk run's own commit | carry | no | in queue |
| 73 | `pane-edge`: a program's own background reaches the pane's edges: the part of a row and of a column the grid does not fill, and the pane's margins, take the colour the program paints its last row (nvim's colour scheme), so no black bands frame an editor; the gap to the key bar is measured on the device | upstreamable later | not yet | in queue |
| 74 | fix in `fork-release` and `ci-workflows`: no push publishes; `promote.yml` publishes one android-apk run of `queue` on an explicit dispatch, only after CI, device-test, netbird-e2e, rex-integration and rex-real passed on its commit and an upgrade-test of that run passed from the newest release (upgrade-test names the run in its run-name and records it in `upgrade-record`), with the run's own APKs, nothing rebuilt | carry | no | in queue |
| 75 | fix in `keyboard-rows`: after the switch, the tab and split-pane cases check that the input method serves the new pane's keyboard view and that what it commits reaches the new pane at Rex, not the one left | carry for now | not yet | in queue |
| 76 | `ime-keys`: Autocorrect is off until the person turns it on, and while the pane's program is on the alternate screen (nvim, htop, less) the keyboard view asks for a visible-password field, the one kind Gboard does not compose words in even under NO_SUGGESTIONS, so `i` reaches nvim as a key; a shell keeps NO_SUGGESTIONS (or autocorrect) and the keyboard's other layouts. rex-real's `typing` job types into real nvim over a real Rex with the emulator's own keyboard (`RealNvimTypingTest`, Autocorrect default, on, off, and a hardware keyboard), and fails on the code before the fix | upstreamable later | not yet | in queue |
| 77 | `keybar-default`: the key bar is always there by default (`key_bar_mode`: always, keyboard or never) and a desk keyboard hiding it is its own switch (`key_bar_desk_hides`), both read from 0.3.10's `key_bar_always` on upgrade and carried by the settings backup; the terminal's ⋯ menu always starts with the command palette and the phone's actions (paste, send a file, insert path, show or hide the keyboard, full screen, compose) | carry | not yet | in queue |
| 78 | fix in `ci-workflows`: promote.yml, promote.sh and upgrade-test say why a re-run android-apk run is refused: each attempt uploads its own `rexpocket-apks` under the same name (run 50914111641 lists two), so neither check finds the single artifact it binds to | carry | no | in queue |
| 79 | fix in `ci-workflows`: upgrade-test drives pocket.212's own home on the old side, runs a real Rex for the release legs, sets Autocorrect, the C-c key and the key arrangement on the old build and checks them and the key bar with the screen keyboard down on the new one; the emulator boots with no PS/2 keyboard (`i8042.nokbd=1`) so Android sees a phone | carry | no | in queue |
| 80 | `keybar-pills` (on 77): any key on any pill and none on a pill: every pill's Add keys offers every key and a key moves to the pill it is added to, the keyboard key may move but stays on a pill, an empty pill is not drawn, one renderer draws every key and `keyBarSplit` shares the width (the default bar as before); each pill is stored on its own (`keybar_left`, `keybar_keys`, `keybar_rest`) beside the one order an older build reads, a 212-era order is split as that build drew it, and the backup writes `pills`; Back puts an open group panel away | carry | not yet | in queue |
| 81 | `term-parity` (on 77): the old release's terminal rows are back: in the ⋯ menu Select text, Copy, Share, Clear and Reset terminal (with a confirm, in place of Rex's unconfirmed actions), Status details and a session group; in the palette next and previous pane, copy pane ID, show or hide the keyboard, select text, back to hosts and the tabs of other loaded sessions | carry | not yet | in queue |
| 82 | `screen-settings` (on 76, 77): Settings › Screen makes the screen's automatic behaviours choices with phone-first defaults stored only once chosen: when the top bar hides (never, with the keyboard, in full-screen programs, or with the keyboard in full-screen programs, 0.3.10's and the default), fitting full-screen programs above the keyboard, the pane edges' colour (row 73's or the terminal's), the key bar in full screen and rotation; Keyboard gains Key by key in full-screen programs, the C-c key as a picker and the old Reset to defaults | carry | not yet | in queue |
| 83 | `back-nav`: Back goes one step back: a Settings page to the page it opened from, a screen opened from Settings back to Settings on that page, Help's entry to its list, Find and Compose closed before the terminal is left, and the app left only from the home; predictive back is on | upstreamable later | not yet | in queue |
| 84 | `parity-settings`: the old release's settings rows are back: Reopen the last tab on launch (on, upstream's, by default; off opens the home), Progress bars while away with its channel row and the watch check row on Background and notifications (whose Reset turns progress bars off), and the update sheet's own messages for offline, rate limited, checksum and signer failures | carry | not yet | in queue |
| 85 | fix in `screen-settings`, appended here and on its branch: the menu and the keyboard keep a button on screen whatever hides the top bar. What the terminal draws to reach them is one function (`termControls`); while the header stays away outside full screen with the keyboard down (Top bar hides in full-screen programs, in nvim) a corner menu button stands in for it, and the keyboard button stays whenever the key bar has its place but is not drawn, header or not. `TermControlsTest` walks every moment under every combination of Key bar, Hide with a desk keyboard, Key bar in full screen, Top bar hides and the pane's resize switch with taps alone; `KeyboardRowsTest` checks Sol's case on the emulator | carry | not yet | in queue |
| 86 | fix in `keybar-pills`, appended here and on its branch: the keyboard key comes off a group's panel as any key does; only the pills keep it (`BarKey.staysOnPill`, and the list says whether its rows come off) | carry | not yet | in queue |
| 87 | fix in `back-nav`, appended here and on its branch: Settings, its page, the screens it opens (the host being edited by its id) and the way back to Settings are saved state, so a recreation brings them back together, and after Android stops the app the model's import and backup sheets are gone and Settings is back on the page they opened from; `BackNavigationTest` recreates the activity and stands in for process death with a new model | upstreamable later | not yet | in queue |
| 88 | fix in `ci-workflows`: upgrade-test stores Autocorrect On on the old build from either default, On up to pocket.212 and Off from pocket.217 (run 51022490286 found pocket.217 starting Off) | carry | no | in queue |
| 89 | `rex-preview-ci`: rex-real takes a Rex channel from a calling workflow (`rex_channel`: `stable`, the default and every push or dispatch of rex-real, is the Rex pinned in `tools/rex/pin.env`; `preview` is the newest build in Superlogical's release manifest, installed only once its SHA256 matches the manifest's); `rex-preview.yml` runs it on `preview` on a queue push that changes how Rex is installed or run and by hand (`gh workflow run 464129776 -R bauchdj/rexpocket --ref queue`: the file is not on the default branch, so only its ID finds it), and weekly once the default branch carries it; required by nothing and never counted by promote.yml. The preview's own tests: the phone settles on API revision 19 with a newer Rex and lists its sessions (`PreviewRexHandshakeTest`), and the app shows a Viewer opened with `session.open_items` and a File browser as panes with what they draw, at the phone's size (`RealRexPreviewBlocksTest`, screens kept). On 1.1.0-preview.2 the leg is red on two findings, for later topics: `RexShapeTest` (Rex sends some events in another order, `hosts_changed` on a resume and `block_closed` after its window's events), and the two blocks keep the size they started with, because the phone sizes every pane with `com.superlogical.terminal.resize`, which Rex now refuses with 409 for a block of another creator (`com.superlogical.viewer.resize` works) and the phone retries each second (on the queue at `78001bde`) | carry | no | in queue |
| 90 | fix in `ci-workflows`: upgrade-test sets the C-c key to Hold on the old build from either row, the one that steps Tap > Hold on a tap (up to pocket.217) or the chooser that opens (from pocket.222, `a85e2b94`), and answers Later to the offer of the newest release that an older old build makes on start, so the newest release and an older `old_tag` both work (run 51115450065 found pocket.222's chooser, run 51131228823 pocket.217's offer of pocket.222) | carry | no | in queue |
| 91 | `rex-blocks`: a size Rex refused for good (a 4xx other than 408 or 429, such as Rex 1.1.0's 409 for a Viewer sized as a terminal) is traced once and sent again only on a new size or a new holder (`PaneSizeSync`, `refusedForGood`), not every second for as long as the pane is shown (preview run 51110887694's Rex log: one 409 a second); a 5xx or a dropped call is still tried again | carry for now | not yet | in queue |
| 92 | `rex-blocks`: a pane is sized with the `resize` of the program that made its block (`<creator_name>.resize`, `resizeMethod`): on Rex 1.1.0 a Viewer with `com.superlogical.viewer.resize` and a File browser with `com.superlogical.fs.resize`, which Rex takes at the phone's revision 19 (probed on 1.1.0-preview.2: both 200, the terminal's 409), so they fill the pane instead of keeping 80 columns; a terminal, a block that names no creator and every pane of a Rex whose welcome says `api_server_revision` up to 31 (1.0.1, the stable release, and the pinned preview.22) keep `com.superlogical.terminal.resize`. ScriptedRex takes a server revision and a pane of another flavor (`flavor`), and refuses the terminal's resize for it with 409 as Rex 1.1.0 does (`BlockResizeTest`, `ResizeMethodTest`) | carry for now | not yet | in queue |
| 93 | `rex-blocks`: an icon the terminal font lacks is drawn, not a missing-glyph box: a cell whose character is private-use (U+E000–U+F8FF, planes 15 and 16, where Nerd Fonts puts its icons) and that the font does not cover is drawn with the bundled Nerd Fonts symbols-only `SymbolsNerdFontMono-Regular.ttf` (Nerd Fonts 3.4.0 at the catalog's pinned commit, SHA-256 `f0f624d9…9561c60`, MIT, `assets/licenses/NerdFontsSymbolsOnly-LICENSE`; `NerdSymbols`, `TerminalView.glyphPaint`), so Rex 1.1.0's File browser shows its folder and file icons on the system monospace (preview run 51110887694's browser shot: boxes). `RealRexPreviewBlocksTest.aFileBrowsersFolderIconIsDrawnNotMissing` compares the folder icon's cell as the pane draws it with the symbols font's and the missing glyph's ink; `docs/terminal-fonts.md` | carry for now | not yet | in queue |
| 94 | `rex-blocks`: RexShapeTest takes out the two orders Rex does not promise before it compares (`unpromised`, the preview.22 fixture rewritten the same way): the phone's `hosts_changed` are compared as a last section, whenever they came (Rex 1.1.0 on CI sent the phone one of its two at once and the other, and the desk's, only during the phone's resume: preview runs 51098899003 to 51110887694, four of four), and `block_closed` goes last in its step (1.1.0 sends it after the window and view events of the same close, preview.22 before). Rex's docs promise neither: `hosts.put`/`hosts.remove` say every connected client receives a `hosts_changed`, `block.close` that it sends `block_closed` and closes the window if the block was the last, and the one order they promise is that `session_destroyed` is the last event about a session | carry for now | not yet | in queue |
| 95 | this document: three rex-real flakes in the known flakes below, with their failing runs and the green run of the same code (`RealNvimTypingTest.aFreshInstallTypesIntoNvimKeyByKey`, `CloseOwnedPaneTest.closingOwnedPaneWithBlockClosedEventTakesNextPaneWithoutStaleDisown`, `PocketSessionTest.aReleasedPaneStaysReleasedWhenItIsShownAgain`) | carry | no | in queue |
| 96 | fix in `rex-preview-ci`'s `RealRexPreviewBlocksTest`: the Viewer case looks for `numbers` on the pane's last row, a key hint the phone's width keeps; `reload`, which it looked for, is one the Viewer leaves out at that width, so the case failed with the Viewer filling the pane (preview run 51158135017's shot: `tab hex · i details · w wrap · # numbers · q close`) | carry for now | not yet | in queue |
| 97 | fix in `perf`'s stream: a pane that closes while its stream is still opening ends the stream at once. Rex ending the stream with 4000 before its WELCOME, or refusing its HELLO as closed (0x03), says no attempt can reach the pane, and `TerminalStream`'s open loop retried it up to five times, asking for a ticket each time. A RESUME refused with the same 0x03 is a stream Rex no longer holds, on a pane still open, and still starts over with a HELLO (`StreamClosedPaneTest`: one ticket and one HELLO for each closed answer; HELLO, RESUME, HELLO and two tickets for the refused RESUME) | carry for now | not yet | in queue |
| 98 | fix in `rex-ownership`'s `FakeRexForClose`: a ticket for a gone pane is refused with `not_found`, as Rex refuses it (`rex-shapes/preview.22.txt`); the fake issued one, so a stream retried after the close opened on a pane that no longer existed and its watch never ended (the `CloseOwnedPaneTest` flake below) | as its topic | no | in queue |
| 99 | fix in `rex-ownership`'s `PocketSessionTest`: `aReleasedPaneStaysReleasedWhenItIsShownAgain` ends each watch only once the phone has its claim's answer (`owning`) as well as Rex naming it the owner (the flake below) | as its topic | no | in queue |
| 100 | fix in `ime-keys`' `RealNvimTypingTest`: each case starts once every broadcast sent so far is delivered (`am wait-for-broadcast-barrier`), and the app is put on any activity Android makes anew, edge to edge first, as MainActivity's `onCreate` puts it (the flake below) | carry for now | not yet | in queue |
| 101 | fix in `ci-workflows`: device-test's optimized launch counts only RexPocket's crashes, those of a process it ran as or that a crash names, with the tombstone crash_dump writes for it (`tools/ci/app-crashes.sh`, its fixtures in CI's `tools/ci/app-crashes-test.sh`), and prints them whether or not RexPocket is still up; it failed on any process's `Fatal signal` (the flake below) | carry | no | in queue |
| 102 | fix in `ime-keys`' `RealNvimTypingTest`: a key on the screen keyboard is tapped once it stays put inside the keyboard's window, and counts once the focused editor shows what it typed (its character added; for Enter, the editor emptied). A tap the editor shows nothing for is pressed again only when the focused editor, its window focus, input type and options are as they were before the tap and Gboard logged building its keys anew (`onCreateInputView`) between the tap's down and a second after its up, both marked in the log with the case's keyboard; a layer switch that brings no key is pressed again on the same evidence; at most twice for a keyboard. Any other tap fails at that key, and a keyboard that has offered a key is never tapped by its layout (the flake below) | carry for now | not yet | in queue |

A stacked topic ("on N") is built on that topic's branch, not on `upstream/master`; its pull
request waits for the one under it. A topic that needs many queue topics at once is built on a
pinned queue commit and is picked after the glue: `base/queue-1219` (the queue up to row 36's
glue) or `base/queue-1220` (the queue up to row 49). It carries until the topics under it land
upstream.

The queue sits on upstream's `3ecd5233` (release 0.3.10), which holds #128 to #131. The two pins
and the topics on them are as they were before those four landed: a topic built on a pin is
rebuilt on the new base when it goes upstream, and the conflicts it then has with the merged Fn
panel and key sending (`PaneInput`) are the ones the queue's rebase already resolved.

**The upgrade check.** Before a run is promoted, `upgrade-test` runs against it, on its commit:
`gh workflow run upgrade-test.yml -R bauchdj/rexpocket --ref queue -f apk_run=<android-apk run>`
(`-f old_tag=<tag>` for another release than the newest published one, which promote.yml does not
accept). Its run-name names the android-apk run and its `upgrade-record` artifact records the run,
the commit and the release it upgraded from, which is how promote.yml finds it. It installs the release
that phones have and seeds it through its own screens: a host from a `rexpocket://add` link and an
SSH host that signs in with a private key (against an sshd on the runner). Then it installs the
queue's APK (the android-apk run's, signed there) over it and checks that the host is there and
that the saved key signs in again without a new host-key prompt. The released APKs are arm64 only,
and the emulator's ARM translation stops the Go Netbird node, so a third job builds the Netbird APK
for x86_64 from the release's tag and from the android-apk run's own commit (whatever ref the
workflow ran on), joins the old build to netbird-e2e's control plane, and checks that the same
Netbird peer comes back online after the update with no new registration. The release legs also
run a real Rex: the old build's Autocorrect, C-c key and key arrangement are set through its
screens and must hold in the new build, whose key bar must be on screen in a terminal with the
screen keyboard down. It holds no secret.

**Parity regression coverage.** Row 61 is checked at the `Connections` boundary by
`ConnectionsRoutesTest.anAlternateAddressConnectsThroughTheAddonsDialerWithoutAProxy`, not only
by feeding an already prepared `RouteVia` to core. Row 65's `BackupApplyTest` applies both a queue
snapshot and a release-format file through the view model and checks stores as well as export.
The account-activation and account-policy hooks already belong to `7b8d240f`; no discarded
`fix-2` patch is needed. The other regression checks are `HostImportMappingTest`'s other-address
round trip, `ProgressNotificationTest`'s away/background OSC progress notification, and
`MultiHostTest.aHostThatFailsOffersRetryAndTheOtherIsUntouched`, whose Retry click must succeed.
Disposable `trial/rp4-proof` and `ci/rp4-route-mutant` branches hold the Actions-only negative
proofs; their mutations and proof workflow are not part of the queue.

**Known flakes**, with their runs (rule 3 of the weekly rebase):
- `CloseOwnedPaneTest.aPaneTakenDuringTheOutageIsNotTakenBackOnReconnect` (`rex-ownership`'s
  area): the reconnect never reached "live and released" in 10 s, rex-integration run 50565869326
  (0 failures in 28 looped runs, CI run 50568847371, and 0 in 150 under CPU load). Its report held
  the likely cause: a `NoSuchElementException` on OkHttp's thread in `RexClient.failPending`,
  which read the waiting calls with `values.toList()` as one of them was answered and removed, so
  the close was never reported and the session never reconnected. Fixed in `rex-ownership` (row
  59), with a test that makes the race deterministic.
- `TailnetControlTest.aFailedStartIsSaidAndRestartTriesAgain` and the restart and forget tests:
  read the node before its own start; fixed in `tailnet-controls` and `tailnet-accounts` (row 57),
  still seen on branches built on the old pins (CI run 50566951211).
- `EmptyHomeTest.theCommandIsCopiedWithATap` (`large-font-wrap`): on the API 34 emulator the
  system's copied overlay sometimes kept the window focus for over 30 s, so the test's clipboard
  read was denied (device-test run 50577517306). It reads as the release's does, holding
  `READ_CLIPBOARD_IN_BACKGROUND` from the shell (`clipboardInBackground`), fixed in row 60.
- `upgrade (netbird-x86_64)` stopped before updating the old .172 build: its Netbird node
  never joined while Pixel Launcher repeatedly stopped responding (upgrade-test 50596860221;
  the two released-APK jobs passed). Re-dispatched explicitly as 50599400937 against
  `trial/rp3-rebase` at `4d9034d4`, with APK run 50592549313. This is not a pass or a silent
  rerun. Its screenshots show empty Netbird fields behind the ANR: after five Wait taps,
  the old helper returned an obscured app tree as usable, so input could hit the system dialog.
  The harness now stops first-boot launcher work, closes only the unrelated Pixel Launcher ANR,
  and refuses app or unresolved ANRs instead of claiming a tap succeeded. Dialog fixtures in CI
  exercise successful recovery, an app ANR, and a persistent launcher ANR. All identity, SSH,
  signing and update checks remain unchanged. Fork CI is push/dispatch only, with no PR trigger.
- `KeyboardRowsTest.aHeldShellKeepsItsTopCursorVisibleBeforeAndAfterClear` went from 50 rows to
  28 (device-test run 50617382532). Not the test's timing: a product race. The keyboard's inset
  reached layout a frame before composition, so the pane shrank while its grid was still unfrozen
  and scheduled its 80 ms settled resize; on that run's ~470 ms frames the freeze came after it, and
  the PTY was resized to 56x28 (logcat: show at 39.086, resize at 39.249). Fixed in `keyboard-rows`
  (row 69): the view asks, as it is measured, whether that layout holds the grid. Covered by
  `KeyboardTest` and two `KeyboardShiftTest` cases on a real pane.
- `KeyboardRowsTest.eachTabGetsItsOwnRuleWithTheKeyboardUp` and `aSplitPaneGetsItsOwnRowsWithTheKeyboardUp`
  lost the keyboard on API 30 only (device-test run 50673635114; both pass on API 34). Not the
  test's timing: every new pane retires the terminal screen, and the retiring screen hid the
  keyboard while the new one handed it on. API 34's log shows the hide, then the show
  (`HIDE_SOFT_INPUT_BY_INSETS_API`, then `SHOW_SOFT_INPUT`): a flicker on every switch. Android 11
  takes Compose's hide, sent a frame later, after the show, so the keyboard stayed down. Fixed in
  `keyboard-rows` (row 69): the app root, which knows a switch from a leave (a tab open passes
  through Home with an open in flight), puts the keyboard away only when the terminal is left.
  `KeyboardRowsTest.leavingTheTerminalPutsTheKeyboardAway` keeps the leave. With the keyboard now
  staying up, the tab case found what the flicker had hidden (device-test run 50677928189, API 30
  and 34): a pane opened with the keyboard up kept its new terminal's 80x24 under the hold and the
  freeze while Rex was told another size. A terminal not yet given a grid now takes the layout's
  (`TerminalSession.sized`; `KeyboardShiftTest.aTerminalOpenedUnderAHoldingLayoutTakesThatLayoutsGrid`).
- `RealNvimTypingTest.aFreshInstallTypesIntoNvimKeyByKey` (rex-real's `typing` job, API 34): the
  phone never took the nvim pane, which was not watched within 30 s; the connection was live but
  no `session.own_block` or `data.connect` was sent (rex-real run 51137260992 on `603973a7`, whose
  code differs from `bf6fba6d`'s, green in rex-real run 51127792786, only in upgrade-test and
  docs). Re-dispatched explicitly as rex-real run 51148427341: green. Again on the queue push of
  the same commit, rex-real run 51151799161, as "nvim did not start" in 30 s. Not the app's
  typing: the test's own activity. The first case starts on a fresh emulator that is still
  delivering the install's broadcasts, and as the system handled RexPocket's `PACKAGE_ADDED`
  (PermissionController and SdkSandboxManager log it) it destroyed the activity and made it anew,
  5 s into the case in 51137260992 and 10 s in 51151799161; the case had put the app on the old
  one with the test rule's `setContent`, so the new one stayed empty while the model and its
  connection ran on. Green runs show the same remake, before the app was put on (rex-preview run
  51162449323, 1.5 s in). Row 100: the case waits for the broadcasts already sent, so the remake
  they bring comes before the case opens the app, and a remake that still comes is met with the
  app put back on it as MainActivity's `onCreate` puts it (a remake forced right after the app
  opens fails the case without that, rex-real run 51185174538, and passes with it, run
  51185179731). One that came while the keyboard types would still take the keyboard down.
  With that fixed, the case failed a second way, at "the words are in nvim's buffer as typed"
  with one key missing ("hello wold" in rex-real run 51200636210, "helo world" in 51200648017).
  The keyboard lost the tap, not the app: the launcher logs each injected touch, and Gboard
  started its input again and built its keys anew between the key's down and its up (54 ms
  apart in 51200636210). On a young emulator, Play services turns its own components off and on
  as its flags arrive, and its package changes restart Gboard. Row 102: a key counts once the
  focused editor shows what it typed, and a tap the editor shows nothing for is pressed again
  only when the editor's state is as it was and Gboard logged building its keys anew between the
  tap's down and a second after its up. Keys Gboard is still building can also sit outside its
  window for a moment (a tap for `e` landed on the app at 109,138 in rex-real run 51217948229),
  so a key is tapped once it stays put inside the keyboard's window. With Play services'
  component changed while the finger is down on the first `l`, the case lost the `l` without row
  102 (rex-real runs 51214931542 and 51214936700). With it, the case pressed the `l` again and
  passed in runs 51220788022, 51220797788 and 51220802332, and kept the `l` in 51220792638, where
  Gboard did not rebuild under the finger. With the window bounded by the tap's marks, it pressed
  the `l` again and passed in run 51339169106, and kept it in 51339175135, 51339179982 and
  51339186758, where Gboard did not rebuild under the finger.
- `CloseOwnedPaneTest.closingOwnedPaneWithBlockClosedEventTakesNextPaneWithoutStaleDisown` (its
  own fake Rex, in rex-real's core tests): a `TimeoutCancellationException` (rex-real run
  51110934613). Re-run as rex-real run 51114873034: green. Again in rex-preview run 51151799298's
  core tests on `603973a7`. The close reached the pane's stream after its socket opened and before
  its WELCOME: `TerminalStream` took the 4000 for a failed open and tried again, and the fake,
  unlike Rex, issued a ticket for the gone pane, so the new stream never ended and the watch's
  join timed out. A product bug as well: against Rex the stream retried five times over about
  4.5 s. Fixed in rows 97 and 98: looped 40 times beside four busy loops with `PocketSessionTest`'s
  flake, the pair failed 5 and 8 times before (rex-real runs 51185162969 and 51187969453; the
  second named each failure, and all eight were this join), and 0 and 0 after (51185168582 and
  51188046518).
- `PocketSessionTest.aReleasedPaneStaysReleasedWhenItIsShownAgain` (rex-real's core tests): a
  `TimeoutCancellationException` (rex-real run 51151799161 on `603973a7`, green in rex-real run
  51148427341 on the same commit). Rex's log in that run: the phone's `session.own_block` was
  answered, then its claim was `lost` (a connection dropped without a close), then the split pane
  was made, and owned, by a new client. The case cancelled its first watch as soon as Rex named the
  phone the owner, with the answer still on its way; a watch cancelled under an unanswered
  mutation retires the control connection, as `mutationCall` must, so the phone came back as a new
  client and the case's saved client id never owned the second pane (a scripted probe, rex-real
  run 51191372233: a watch cancelled with its own_block unanswered leaves a new client id, five
  times of five; cancelled once the phone owns the pane, the same one). Fixed in row 99.
- device-test's `optimized launch` (API 34 minified): failed on a `Fatal signal` that was another
  app's, `com.google.android.googlequicksearchbox`'s SIGILL, with RexPocket up and every minified
  class passing (device-test run 51162420429; its second attempt green). Fixed in row 101.

Fork behaviours still missing: none is known. The one a ported test had set aside, sheet rows that
wrap a long label at large font sizes (fork `c4ede2ce`, `378b3fdf`; five `LargeFontTest` cases),
is in the queue as `large-font-wrap` (row 60). A review of the queue against the fork's release
found five gaps, closed in rows 61 to 65: other addresses of an add-on host could not connect, the
settings backup and the host list left out parts the release carries, background progress
notifications were not raised, and a test passed without its click.
The inventory with the detail per topic is in tau,
`spikes/d1-component-probes/rexpocket-inventory/`.
