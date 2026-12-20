# Permanent fork signing and recovery

The fork's phone APKs use one permanent signing identity. A build type describes optimization
and debugging, not whether its signer is disposable: both `optimized` and `debug` phone builds
must keep this key across runs, machines and CI cache eviction.

## Public identity

| Field | Value |
| --- | --- |
| Keystore | JKS, RSA 3072-bit key |
| Alias | `rexpocket-fork` |
| Certificate SHA-256 | `D9:8C:73:B2:38:E1:28:B3:3C:B8:76:82:8A:8F:A5:BD:2D:73:89:4B:D7:D6:44:C7:8D:34:AB:C7:86:55:C5:BB` |

This fingerprint identifies the public signing certificate; it is not a private key. Never
commit private key bytes, the JKS, password files or password values to the repository, docs,
logs or artifacts. Base64 is an encoding, not encryption.

### Why one reinstall is unavoidable

The previous phone signer lived only in an Actions cache. That cache is gone, and the old
private key cannot be recovered from an installed APK or its public certificate. Android
refuses an in-place update signed with a different key, regardless of whether either APK is
called debug or optimized. Moving from that lost signer to this permanent fork signer therefore
requires one uninstall/reinstall, not another build flag or a regenerated debug keystore.

Export before uninstalling: uninstall erases the app's local data, so write down or export the
hosts, SSH credentials and tailnet sign-in first, then uninstall, install `rexpocket.apk` and
import or enter them again. Subsequent builds using this same key can update in place subject to
Android's package/version rules. Do not rotate the key casually: losing it again recreates this
migration problem.

## CI and the phone APKs

The [android-apk workflow](../../.github/workflows/android-apk.yml) publishes the usual
`rexpocket-apks` artifact:

| APK | Purpose |
| --- | --- |
| `rexpocket.apk` | The optimized app, which the updater installs |
| `rexpocket-netbird.apk` | The optimized app with Netbird embedded (`-Prexpocket.netbird=true`); it replaces `rexpocket.apk`, and its updater installs this one |
| `rexpocket-debug.apk` | Debuggable version of the same app |

All must be signed with the public identity above, and the workflow checks it. They share a
package and a version, so any installs over the others. See [R8](r8.md) for build-type and
mapping details. The workflow runs for every push to `queue` and on dispatch, and only builds and
checks: it never publishes (below). A variant that is built separately (another APK of the same
run) slots in beside the default build and is added to the signer and version lists and to the
assets of `tools/ci/promote.sh` and the promote workflow.

The repository Actions secrets are:

- `REXPOCKET_KEYSTORE_BASE64`: base64-encoded permanent JKS.
- `REXPOCKET_KEYSTORE_PASSWORD`: the store password.
- `REXPOCKET_KEY_ALIAS`: `rexpocket-fork`.
- `REXPOCKET_KEY_PASSWORD`: the key password.

All four repository secrets were set for this signing recovery on 2026-12-19.

CI decodes the supplied JKS into a private temporary file and uses the
`-Prexpocket.debugKeystore=<file>` path API for every build. When that property is
supplied, `REXPOCKET_KEYSTORE_PASSWORD`, `REXPOCKET_KEY_ALIAS` and `REXPOCKET_KEY_PASSWORD` are all
required, with no default credentials. Missing or empty secrets, an invalid key, or a signer
mismatch must stop publication: never generate a replacement key, restore a signer from an
Actions cache, or fall back to a runner's debug key. Ordinary local debug builds without that
property retain the machine's normal debug signing; they are not the published fork signer.

## How updates flow

The in-app updater reads **this fork's** GitHub releases, `bauchdj/rexpocket`
(`ForkRelease.FEED`, newest 30). It no longer reads upstream's feed, whose APKs are signed with
another key and could never install over the fork.

### What CI publishes

Only the [promote workflow](../../.github/workflows/promote.yml) publishes, on an explicit dispatch
that names one android-apk run of `queue` (`-f apk_run=<id>`; `dry_run` defaults to true and only
checks). A push to `queue`, the weekly rebase's force-push included, builds and checks the APKs and
nothing more. The promote workflow's check job (`tools/ci/promote.sh`) refuses, naming every missing
or failed check in the job summary, unless the run is a successful android-apk run on `queue`; CI,
device-test, netbird-e2e, rex-integration and rex-real each have a successful run (every job of its
latest attempt) on the run's very commit; an upgrade-test of that very run, on that commit and from
the newest published release, succeeded (found by its run-name, proved by its `upgrade-record`
artifact, which also names the `rexpocket-apks` artifact it installed: it must be the run's one
artifact still); the run's `rexpocket.apk`, `rexpocket-netbird.apk` and `rexpocket-netbird-addon.apk`
can still be downloaded (signed APKs are kept 3 days), verify with `apksigner` as exactly the
permanent signer (`d98c73b2…55c5bb`), are the right packages and carry the run's one version; and
`v<versionName>` is not published yet. Then its publish job, the one job with `contents: write`
(dispatched on `queue`, `dry_run=false`), downloads the same artifact, checks each file's SHA-256
against what the check job verified, tags the run's commit and attaches those bytes to the
pre-release `v<versionName>`: nothing is rebuilt, so the APKs keep the versionName and versionCode
they were tested with. It holds no signing secrets. The debug APK is never published, so a
debuggable build cannot appear in the feed. The release is created as a draft and published after
every asset is attached, so the updater never sees it half uploaded.

| Trigger | Release | Channel | `versionName` | `versionCode` |
| --- | --- | --- | --- | --- |
| promote, `dry_run=false`, every check green | pre-release `v<upstream>-pocket.<run>` of that android-apk run | Preview | `<upstream>-pocket.<run>` | `1000 + run` |
| push (or dispatch) of android-apk on `queue` or any other branch of the queue line | none: the APKs are built and checked, nothing is published | | `<upstream>-pocket.<run>` | `1000 + run` |
| push (or dispatch) on `ccr-30ee0e05-w78lcg` (that branch's own workflow file, for a rollback only) | pre-release `v0.1.4-preview.<run>` | Preview | `0.1.4-preview.<run>` | `1000 + run` |

An android-apk run whose APKs have expired is not promoted: dispatch android-apk on `queue` again
(a new run number, the same commit), run upgrade-test against the new run, and promote that one;
the other tests on the commit still count.

`<upstream>` is upstream's own `versionName` in `app/build.gradle.kts` (`0.3.10`), which the
queue's weekly rebase brings in with upstream's commits; `<run>` is the workflow's run number, which
only ever grows (a re-run of the same run reuses it, and a release's APK is never replaced). The
`versionCode` of every CI build is `1000 + run`, always above upstream's own codes (58 at upstream
0.3.10) and never reset by history rewrites or a rebase onto upstream, which a commit count would
be. Local builds without CI's `-Prexpocket.versionName`/`-Prexpocket.versionCode` keep upstream's
pair; they are signed with a machine key anyway and are not meant to update over a CI build.

The updater orders by `versionName`, Android by `versionCode`. Both rise together: the run number
grows within an upstream version, and upstream's version only grows. Every `-pocket.N` ranks above
every build of the old line (`0.1.4-preview.N`), whose base was lower. The fork publishes no
finished release: a `v<upstream>` would be upstream's version, not the fork's, so every fork build
is a pre-release and the Preview channel is the fork's channel.

Only the ten newest fork pre-releases (`-preview.N` and `-pocket.N`) are kept, so the feed's page of
30 always holds the newest. Older releases are deleted but their tags stay: the queue is rebased, so
a published build's commit stays reachable only through its tag.

### What the app does with it

- **Channel.** Settings → Updates has the channel row. *Stable* is offered finished releases only;
  *Preview* is offered the newest release by version, pre-releases included. A build that never
  chose follows what it is: a `-pocket.N` or `-preview.N` build starts on Preview. Only newer
  versions are offered; switching to Stable never offers an older build.
- **Asset.** The default build takes `rexpocket.apk` by exact name, so never the debug APK; a
  build with Netbird embedded takes `rexpocket-netbird.apk` (`BuildConfig.EMBEDDED_NETBIRD`,
  `ForkRelease.apkName`).
- **Verification.** After the download matches the feed's size and SHA-256, the updater asks
  Android to read the APK (`PackageManager.getPackageArchiveInfo` with signing certificates, which
  verifies the signature block) and accepts it only if its package is RexPocket's, it carries
  **exactly one** signing certificate equal to the permanent signer, the installed copy has that same
  signer, and its `versionCode` is higher than the running app's. Otherwise the file is deleted, the
  row reports the failed update (Diagnostics says which verdict), and the installer is never
  opened. The signer cannot be read before the download, so the *offer* ("v… is available") rests
  on the feed; what is offered for **installation** is only ever a verified file. Upstream's own
  releases are signed with another key and are refused the same way.
- **Checks.** Once a day at start, and whenever the row is tapped.

### One reinstall, then in place

The phone's current app has the lost cache key, so one uninstall/reinstall is needed (see above):
export, uninstall, install `rexpocket.apk` from the newest release at
<https://github.com/bauchdj/rexpocket/releases>, import. From then on every release is signed with
the same key and the app updates itself in place.

The updater's tests are `ForkUpdateTest` and `AppUpdateTest` (core: the fork's feed shape, the
asset by name, channels, version order, signer verdicts).

## Private custody and encrypted backup

Local private files live outside the repository:

```text
~/.config/rexpocket/signing/                 mode 0700
  rexpocket-fork.jks                        mode 0600
  store-password                           mode 0600
  key-password                             mode 0600
```

The age-encrypted backup was created locally on 2026-12-19 at
`~/.config/rexpocket/signing/rexpocket-signing-20261219.tar.gz.age`, with companion
`~/.config/rexpocket/signing/rexpocket-signing-20261219.tar.gz.age.sha256`, both mode 0600.
Its ciphertext SHA-256 is
`b2058ec8c4bb62a2502c631e96cbe7f80f0f8f88a09dbf39bdb8b55ab3134e37`.
The tar archive contains exactly the JKS and both password files, using their relative filenames
above. Encrypt directly from tar rather than leaving a plaintext archive behind. The archive was
encrypted to both public age recipients:

- Mac: `age1z6zuxq8f9rlskqsge7yy685lku4c3y6h2pfxrayn7nnk5taqeplq4waycy`
- Recovery: `age1r2z70ln2af8xywnjvq4hdyf70tymatky45fy9x6dpapahrtsn36s974z92`

Either matching private age identity can decrypt the backup; recipients alone cannot. Keep the
private age identities out of this repository and separate from the encrypted archive.

Intended remote archive:

```text
fileninja:/mnt/external/root/usr/bauchdj/device-backups/macbooks/macbook-pro-m1-max/rexpocket-signing-20261219/rexpocket-signing-20261219.tar.gz.age
```

The remote directory must be mode 0700 and the archive and checksum files mode 0400. Status:
**fileninja copy pending a non-founder route**. This is a planned destination, not a claim that
an off-machine copy exists; the parent integration task owns the upload.

## Restore the existing identity, never generate another

1. Obtain the encrypted archive and its `.sha256` companion, plus either matching private age
   identity. Work locally in a private directory; do not print passwords or enable shell tracing.
   Verify the archive checksum before decrypting (`shasum -a 256 -c` from the directory containing
   the pair). The checksum detects copy damage; age also authenticates the encrypted contents.
2. Restore into a **new, empty** private directory, not over live signing files. For example, in
   Bash, set `archive` to the encrypted archive's absolute path and `identity` to the private age
   identity file's path, then run:

   ```bash
   restore_dir="$HOME/.config/rexpocket/signing-restored"
   (
     set -euo pipefail
     umask 077
     mkdir -p -m 700 "$HOME/.config/rexpocket"
     mkdir -m 700 "$restore_dir"
     age --decrypt --identity "$identity" "$archive" | tar -xz -C "$restore_dir"
     chmod 600 "$restore_dir/rexpocket-fork.jks" \
       "$restore_dir/store-password" "$restore_dir/key-password"
   )
   ```

   The subshell keeps these shell options and umask local; `restore_dir` remains available for the
   certificate check below. The second `mkdir` deliberately refuses an existing restore directory.
   If any command in the subshell fails, stop and do not use the partial restore. No plaintext tar
   file is needed.
3. Verify the restored **public certificate before use**, reading the store password from its
   private file rather than putting it on the command line:

   ```bash
   keytool -list -v -storetype JKS \
     -keystore "$restore_dir/rexpocket-fork.jks" \
     -storepass:file "$restore_dir/store-password" -alias rexpocket-fork
   ```

   Confirm the alias, RSA 3072-bit key and certificate SHA-256 against the public identity above.
   Stop on any mismatch; do not substitute a new key. Only then put the restored files into the
   canonical private signing directory, retaining directory mode 0700 and private file mode 0600.
4. Restore/update the **same four repository secrets** listed above from the verified JKS and
   password files. Transfer values through private input/files, never docs, chat or logs. Restore
   the signer, not a new identity. Before distributing APKs, use `apksigner verify --print-certs`
   on each APK and compare its signer SHA-256 with the public certificate above (ignoring
   only colon separators and letter case).
