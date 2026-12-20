# The Netbird add-on

Embedding Netbird costs every user 30 MB, and most use Tailscale. So the default build offers
Netbird through a second app, installed only by those who want it, and the build with Netbird
embedded (`-Prexpocket.netbird=true`, see [R8](r8.md)) stays as it was. CI publishes three phone
APKs, all signed with the [permanent fork key](signing.md):

| APK | Gradle | App id | Netbird |
| --- | --- | --- | --- |
| `rexpocket.apk` | `:app:assembleOptimized` | `me.leaver.rexpocket` | through the add-on: "Netbird (add-on)" |
| `rexpocket-netbird-addon.apk` | `:netbirdaddon:assembleDebug` | `me.leaver.rexpocket.netbird` | runs the node |
| `rexpocket-netbird.apk` | `:app:assembleOptimized -Prexpocket.netbird=true` | `me.leaver.rexpocket` | embedded; no add-on |

## A bound service, not a port

The add-on's `NodeService` is exported only behind `me.leaver.rexpocket.netbird.permission.NODE`,
a `signature` permission, and checks it again on every call. Both apps declare the permission (from
`:netbirdaddon-api`'s manifest), so either may be installed first, and Android refuses an app with
another key that declares it. The add-on starts its node with `Netbird.StartPrivate`, which opens no
SOCKS5 proxy: nothing listens on loopback.

RexPocket checks the other way too: before it binds, the add-on's package must be signed with
RexPocket's own key (`checkSignatures`). Without that, an app of another key installed under the
add-on's name would be handed setup keys and connections; now it is refused.

The interface is `INetbirdNode` (AIDL, in `:netbirdaddon-api`, which both apps depend on):
`version`, `start(hostname, setupKey, managementUrl)`, `stop`, `state` and `ping` (the JSON the Go
library already reports, so the status screens work unchanged), `dialError`, `dial(host, port,
timeout)`, a listener for state changes and `keepRunning`; since revision 2 also `revision`,
`startProfile` and `forgetProfile`, for accounts; since revision 3 `exportIdentity` and
`importIdentity`; revision 4 adds no call, but its `forgetProfile` also deletes the first account's
registration, which an older add-on refuses. A failure is an `IllegalStateException` with the
node's own words, which Binder carries. `InterfaceTest` pins the transaction codes, so calls are
only ever appended.

## Dialing

`dial` returns a `ParcelFileDescriptor`: one end of a Unix socket pair, whose other end the add-on
pipes to the Netbird connection (`Node.DialFd` in `tailnet/netbird/dialfd.go`, with half closes
passed on). In RexPocket the descriptor is a `java.net.Socket` through a custom `SocketImpl`
(`core/…/DialedSocket.kt`, `FdStream`), so the Rex connection and the SSH tunnel take it where they
took a SOCKS proxy: `TailnetNode.dialer` is set, `RexClient.defaultHttp(dialer = …)` gets
`DialedSocketFactory` with `UnresolvedDns` (the name reaches the add-on as it is), `SshSettings.dialer`
does the same for JSch, and the host dialog's Test connection takes `CheckRoute.dialer`. Read
timeouts are a `poll` before each read; a close shuts the socket down first, which wakes a blocked
read.

## Versions

Two numbers say what an add-on speaks (`NetbirdAddon`):

- `VERSION`, the base protocol. RexPocket uses only an add-on of its own `VERSION`, checked right
  after binding. An add-on of another one is not used, and the error says which side to update.
- `REVISION`, the calls added since. Binder answers a call the add-on does not have with an empty
  reply, which reads as 0 and does nothing, so RexPocket asks `revision(itsOwn)` and reads 0 as 1,
  and never makes a call of a revision the add-on does not speak. The service also declares its
  revision as `<meta-data>`, so the app knows what an installed add-on can do without binding it.
  The revisions so far: 2 accounts (`REVISION_ACCOUNTS`), 3 the node's identity
  (`REVISION_IDENTITY`), 4 removing the first account (`REVISION_FORGET_FIRST`). Until the add-on is
  of revision 4, the first account's removal stays queued with the app's settings and is done once
  the updated add-on is bound.

The add-on carries RexPocket's version name and code (read from `app/build.gradle.kts`, and
`-Prexpocket.versionName`/`versionCode` in CI), so a release's two APKs match by name, and an add-on
is "older than RexPocket" when its revision or its version name is lower (`AddonPackage.olderThan`).

## Updating the add-on

The app's updater keeps installing the app's own APK, picked by exact name
(`ForkRelease.apkName`); it never takes the add-on. When the add-on is older, the Tailnet dialog says
so and offers **Update the add-on** (`AddonUpdates`): it reads the same releases feed, takes
`rexpocket-netbird-addon.apk` of the release of the app's own version (else the newest older one
that carries it, never a newer one: `addonReleaseFor`), checks the size and SHA-256 the feed gives
and the signer, as the app's updater does, and opens Android's installer. A release without the
add-on opens the releases page instead.

## When the add-on dies

The binding uses `BIND_AUTO_CREATE`, so Android binds again after the add-on's process ends.
Meanwhile the state reads "Starting", with "The Netbird add-on stopped. RexPocket is starting it
again." as its health line; once bound, the client starts the node again with the same settings,
without a setup key (the add-on kept its registration). A dead binding (the add-on updated or
removed) is made again. Not installed, signed otherwise, or not answering in 10 s: the start fails
with that reason.

While RexPocket is on screen, its binding gives the add-on RexPocket's own importance. When the last
activity stops and background alerts are on, RexPocket calls `keepRunning(true)` and the add-on
becomes a foreground service for as long as its node runs; when RexPocket unbinds or its process
ends, the add-on stops its node.

## Code layout

- `tailnet/netbird/` (Go): `StartPrivate`, `DialFd`, and their stubs in `unavailable.go`.
- `core/`: `DialedSocket.kt`, `StreamDialer`; `TailnetBackend.NetbirdAddon`.
- `netbirdaddon-api/`: the AIDL, `NetbirdAddon`'s names, versions and permission.
- `netbirdaddon/`: the add-on app, its `NodeService` and `Nodes` (the node and its accounts).
- `app/src/addon/` (compiled into the default build only, with `src/testAddon` and
  `src/androidTestAddon`): `AddonClient`, `NetbirdAddonBox`, `FdStream`, `AddonUpdates`, and the
  Tailnet dialog's note. `app/src/netbird/` is what the embedded build has in its place.
- `tools/build-tailnet.sh`: `REXPOCKET_NETBIRD=addon` writes
  `netbirdaddon/libs/tailnet-netbird-addon.aar` (Netbird alone, no Tailscale; not checked in), and
  never touches `app/libs/tailnet.aar`.

The add-on's accounts, identity export and import, and removal calls are part of the interface and
of `AddonClient`. The app runs an account on the add-on's registration for it (the first account on
the add-on's first one, so a phone that joined keeps its node), removes an account's registration
when the account is removed, and shows accounts only while the installed add-on has them.
