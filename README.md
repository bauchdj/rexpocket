<p align="center">
  <b>English</b> · <a href="README.zh-CN.md">简体中文</a> · <a href="README.zh-TW.md">繁體中文</a>
</p>

# RexPocket

An Android client for [Rex](https://www.superlogical.com/rex), the terminal multiplexer. It shows every session on
your own Rex servers, down to the tab, and opens any pane as a full-screen terminal you type into
directly. It talks to your Rex and nothing else - on the local network, over your tailnet through a
Tailscale node built into the app, or through the computer's own SSH daemon.

| Home | Terminal | Terminal at night |
| --- | --- | --- |
| ![Home](docs/screenshots/home-en.png) | ![Terminal](docs/screenshots/terminal-en.png) | ![Terminal at night](docs/screenshots/terminal-dark-en.png) |

On a tablet or in a desktop window the list stays beside the open pane - a session or a tab is
switched without leaving the terminal it was showing, and the dock is one hand's reach wide.

| Tablet: the list beside the pane | Tablet: a sheet at the platform's width |
| --- | --- |
| ![Tablet](docs/screenshots/tablet-panes.png) | ![A sheet on a tablet](docs/screenshots/tablet-sheet.png) |

| Settings | Themes | Tabs |
| --- | --- | --- |
| ![Settings](docs/screenshots/settings-en.png) | ![Themes](docs/screenshots/themes-en.png) | ![Tabs](docs/screenshots/tabs-en.png) |

Settings is a page per subject with a search field under the list; themes are six terminal palettes,
each shown with the colours it brings; the tabs of a session open as a grid of preview cards.

| Switching panes: where that pane sits in its tab |
| --- |
| ![Where the pane sits](docs/screenshots/pane-hint-en.png) |

Both splits look alike on a phone that shows one pane at a time. For a moment after a switch the tab's
layout is drawn in the corner, to scale, the pane on screen filled - taken from the layout tree Rex
sends with the window, so a pane that spans two rows is drawn that way.

## Features

- **Every host, session and tab on one screen.** Each tab shows what runs in it - pi, Claude,
  Codex, an editor, or a shell - with its own mark and the title its program set, and a blue dot
  while a program in it is working or waiting for you.
- **Launch templates.** A host's New tab offers a blank tab and the templates you saved for it: a name, a
  directory and a command, such as `~/src/api` and `claude`. A template opens a tab that starts in
  the directory and runs the command, and is a shell there when it ends. The same sheet adds, edits,
  orders and deletes templates.
- **A real terminal.** The pane is drawn by Ghostty's emulator from Rex's own stream: a snapshot of
  the whole terminal first, then its output as it comes. Colours, scrollback and full-screen
  programs are exactly as on the desk.
- **Made for the phone.** Typing goes straight into the pane. A floating dock holds the keyboard,
  Return and a key row: `esc`, `C-c`, arrows that repeat while held, Tab, Return, `ctrl`, paste, a paperclip and `/`.
  Settings → Keyboard → Arrange keys moves, adds and removes the keys on each pill of the dock, including optional `Shift` and `Alt` keys (hidden by default), and makes key groups. Any key can go on any pill, the command palette and the keyboard key too, and a pill left with no keys is not drawn. `C-c` can be made to need a hold while the
  program is idle, so a stray tap cannot wipe a half-written prompt, or taken off the bar in Arrange keys (`ctrl` then `c` still sends it). `Fn` is a key group: it pins a panel of Home, End, PgUp, PgDn, Ins, Del and
  F1-F12 and the symbols `` | ~ ` \ / - _ ``; the modifiers held in the row apply to them. Hold `ctrl` for
  `C-c` `C-d` `C-z` `C-r` `C-l` `C-a` `C-e` `C-w` `C-j`. Hold Tab and slide to `S-Tab`, `C-Tab` or `C-S-Tab`
  to send Shift+Tab, Ctrl+Tab or Ctrl+Shift+Tab. A split shows one pane at a time, with a bar to move between
  them, and for a moment after a switch a small map of where that
  pane sits in the tab. **The keyboard does not resize a shell or an agent** - the pane
  follows its lowest content without ever pushing the cursor off the top: an old screenful below a
  prompt cannot hide it, including after `clear`. The grid is never redrawn just for the keyboard -
  **but a full-screen program on the alternate screen (nvim, htop, less) is given the rows the keyboard leaves**,
  since it fills every row and has no history to scroll the hidden ones back from. A shell resumed
  from an editor keeps that last grid while the keyboard stays up; hiding it restores the whole pane.
  Even two or three landscape rows are sent unchanged, not rounded up.
  In a compact window the header also steps aside for a held shell: it must leave room for the
  cursor, not consume the whole viewport above the keyboard.
  An open keyboard follows a tab or split-pane switch, even through a tab's reconnect or briefly
  missing pane metadata. A keyboard hidden before the switch is not reopened.
  Keyboard focus is not handed back to the pane merely because its window rotates or loses focus;
  explicitly hiding the screen keyboard hands typing back to a connected hardware keyboard.
  **A keyboard on the desk takes the dock
  away**, since it has every key on it. Paste and attach stay in the menu.
- **Links.** Long-press a link a program printed, or one it set as a hyperlink, to open, copy or
  share it.
- **Find.** Search a pane's scrollback from the menu or the command palette: every match is
  highlighted, and next and previous move the pane from one to the next.
- **Keyboard shortcuts.** On a desk keyboard the app takes a few keys of its own - Ctrl+Shift+P (or
  Command+Shift+P on a Mac keyboard) for the command palette, Ctrl+Shift+F for Find, Ctrl+Tab for
  the next tab, Ctrl+= and Ctrl+- for the tab's text size - and sends every other key to the
  program. Ctrl+Shift+/, the menu and Android's own helper (Meta+/) list them all.
- **Pane output.** ⋮ → Copy output or Share output takes the pane's screen and scrollback as text,
  each line as the program wrote it. The menu over a text selection also shares it or pastes.
- **Files and images.** Pick any file on the phone and send it to the pane you are looking at.
  Rex stores it on the computer and types its path itself, so a screenshot can go straight into an
  agent's prompt.
- **Insert path.** Browse the folders of the computer from where the pane's program is, from the
  menu or the command palette, and tap a file or folder to type its path at the cursor, quoted for
  a shell. Nothing runs until you press Return.
- **`rex open` on the desk opens on the phone.** `rex open <url|file>` at the computer, aimed at
  this phone, opens a web or mail link in the phone's own app for it, or fetches the file from the
  computer (up to 100 MiB) and opens it in the viewer the phone has for its type. Nothing opens
  unless RexPocket is in front on an unlocked phone; anything else is refused, and Rex says why.
- **Themes.** Six terminal palettes - Auto, Merino Light, Slate Dark, Pure Black, Solarized Light
  and Tokyo Night - in Settings → Themes, each listed with the background and cursor it brings.
  Auto follows the design mode, so the pane turns with the rest of the app.
  Terminal colours on the same page can be set apart from the app: Match app, Always dark or Always
  light, so a light app can keep a dark pane and a dark app a light one.
  The same page sets the app's text size (System, 85% to 150%); the terminal keeps its own.
- **A tab grid.** The tabs of a session open as a grid of cards: the program in front, the working
  directory, a line per pane with its programme and status, and what the tab is waiting for. A card
  at the end adds a tab, a long press opens the tab's own actions, and a long press on a pane in the
  bar opens that pane's.
- **Progress bars.** A program's progress report (OSC 9;4) shows as a thin bar over the pane, under
  its segment in the pane bar, and under its tab's row on the home screen: in the accent colour
  while it works, red for an error, amber when paused, a moving piece when the program cannot say
  how far along it is. A bar goes when the program removes it, exits, or stops reporting for 15
  seconds.
- **Background alerts.** Optional: the app stays connected while it is away and notifies you when a
  program waits for approval, an answer or a login, fails, finishes, or asks for a notification. A
  pane has one notification, which **Approve** and **Deny** answer for an agent's approval prompt
  (Claude Code, Codex, omp), which **Reply** answers, with your quick replies as its choices, and
  **Interrupt** stops, all without opening the app. **Mute tab** silences the pane's tab until you
  unmute it from the tab's ⋮ menu. Each kind of alert has its own switch. Tap the alert to open
  that pane. Needs you offers the same buttons on its rows, and Reply there has a **Compose** button
  for a longer prompt; the quick replies are kept in Settings › Terminal › Quick replies and are in the command
  palette.
- **Home screen widget.** Per connected host, how many tabs are blocked, failed, done and working,
  counted as the Activity view counts them, with when they were read. Tap it to open Activity. With
  background alerts on the counts follow the programs; with them off they are the ones from when the
  app left the screen, and the widget says so.
- **Private when you want.** Settings › Security locks the app behind the phone's fingerprint, face or
  screen lock, after the wait you choose, and can block screenshots and the picture in recent apps.
- **Quick Settings tiles.** One tile turns background alerts on and off. Three more, each bound to a
  host or the tailnet you pick, connect it, try it again after a failure, or disconnect it with a
  tap, and show its state. A tap on a tailnet that needs a sign-in opens the app, and one that hosts
  are connected through asks first. Add one from a host's menu, the tailnet's sheet or Settings ›
  Background and notifications; a long press opens that page.
- **Works beside the desk.** The phone holds only the pane it shows and sizes it to the phone; the
  desktop keeps its own tab. **Release** hands a pane back to the desk until you **Take over**.
- **Your tailnet, without the Tailscale app.** The app runs its own Tailscale node, so a host is
  reachable by its MagicDNS name or `100.x` address without taking the phone's VPN slot.
- **Netbird instead of Tailscale.** The app can also run a Netbird node, joined with a setup key from
  the Netbird dashboard (Netbird Cloud or a management server of your own), so a host is reachable by
  its `host.netbird.cloud` name or `100.x` address. Settings › General › Tailscale offers the choice.
  The default build offers **Netbird (add-on)**: Netbird runs in the RexPocket Netbird add-on,
  `rexpocket-netbird-addon.apk`, a second app with no icon that you install beside RexPocket from the
  same release (RexPocket only talks to an add-on signed with its own key). A build made with
  `-Prexpocket.netbird=true` has Netbird built in instead, about 30 MB larger, and needs no add-on.
- **The tailnet at a glance.** A line at the top of Home says where the node is - starting,
  signing in, connecting, connected as a named device - and turns into a card with the action
  (Sign in, Try again) only when you have something to do. Tap it for the node's details and the
  tailnet's devices; a device that is not a host yet opens Add host filled in. A host that cannot be
  reached says why: the device is offline, the tailnet has no such name, nothing listens on Rex's
  port, or the node needs a sign-in. The sign-in page opens by itself only right after you ask for it.
- **You decide when the tailnet runs.** Disconnect it from its sheet (with a confirm naming the hosts
  that go with it, and a Reconnect to bring them back) and it stays off until you connect it, or a
  host on it. Settings › General › Background connections sets whether it stays up while the app is
  open or starts only when a host needs it, how long it waits after the last host, what it does
  while you are away, and whether it tells you when it needs a sign-in or stops working.
- **Several accounts on one tailnet backend.** The tailnet's sheet lists the accounts on this phone,
  for Tailscale and for Netbird (in the add-on once it is updated to a version with accounts): add one
  (Tailscale signs in on its own, Netbird asks for a setup key), switch between them, rename or remove
  one. Each keeps its
  own sign-in, and a host can say which account it is on; connecting a host on another account
  switches to it, with an Undo. Leave tailnet asks first, and can forget the sign-in too, so joining
  again asks for one.
- **Hosts over SSH.** Add `ssh://host` and sign in with an account and a password or a private key;
  the app reaches Rex through the SSH daemon the machine already runs - no Rex port has to be open.
  The host key is shown and pinned on the first connection; a changed one stops the connection
  until you confirm it. A tailnet address is still dialed through the built-in node. The host
  dialog can generate a key on the phone and show its public half for `authorized_keys`.
- **Test connection.** The host dialog tries the host as typed, step by step - the tailnet or the
  name, the port, the SSH host key and sign-in, Rex and its API revision - says in plain words
  which step failed and what to do, and offers to trust a new SSH host key for the test. Nothing is
  saved until Save.
- **Hosts from a link.** `rexpocket://add?addr=<address>&name=<name>`, tapped in a message or read
  from a QR code by the phone's camera app, opens Add host filled in. The link holds an address and
  a name, never a password or a key, and nothing is saved until you tap Save. `tools/host-link.sh`
  prints one, and its QR code when `qrencode` is installed.
- **Import and export hosts.** Settings › Remote hosts and the empty home screen have Import hosts: pick
  a `rexpocket-hosts/1` file (names, SSH addresses and host keys), paste one from the clipboard, open
  one with "Open with", or ask the Rex a connected host runs for the hosts it knows. A review lists
  what is new, changed or unchanged before anything is written; nothing is ever removed, and a pinned
  host key is replaced only when that host is confirmed on its own. Each new SSH host gets a key of
  its own, shown afterwards as `authorized_keys` lines and JSON to install. Export hosts writes or
  shares the same file from the phone's SSH hosts, never a password or a key.
- **Back up settings.** Settings › General › Backup writes or shares one `rexpocket-settings/1` file
  with the appearance, terminal font and key bar, gestures, Security, notification and background
  choices, the Home view and the hosts, and reads one back (pick it, paste it, or open it with "Open
  with"). SSH passwords and keys go in only when you set a passphrase, sealed with AES-256-GCM under
  a key from PBKDF2; without it the file holds no secret. Include tailnet identity seals each Tailscale
  and Netbird node's identity the same way, so a reinstalled app is the same node with no new sign-in;
  it is restored only on a phone that holds no login for that account and does not run it. The review
  shows each change before anything is written, and names the parts of a file from another build that
  this one does not restore.
- **Knows when it is old.** Once a day, and whenever Settings › About is tapped, the app asks its
  GitHub releases whether a newer build exists and says so; nothing is downloaded until you ask, and
  Android asks once for permission to install it. The update channel says what counts as newer:
  **Stable** takes finished releases only, **Preview** takes the newest published, alphas and betas
  included. A build that has never chosen follows what it came from.
- **Help that shows you.** Settings › Help and guide, the terminal's ⋮ menu and the command palette search every
  feature by what you want to do. Show me opens the screen that has it and rings the control; a quick
  tour of five stops on the home runs once on a new install and from Help any time.
- **Light and dark.** Follow the phone by default, or choose Light or Dark in Settings → Design. The
  interface is available in English, Simplified Chinese and Traditional Chinese.

## Set up the computer

Rex has to be reachable from the phone: over the local network, over a tailnet, or through SSH.

**On the local network.** Start Rex with a plaintext port:

```sh
rex server start --extra-listen :7297 --allow-anonymous
```

Anyone who can reach that port has full access to that Rex, so open it only on a network you
trust.

**Over a tailnet.** Turn on Rex's built-in Tailscale on the computer; it serves Rex over HTTPS
at its MagicDNS name. Nothing has to be opened on the router.

**Over SSH.** Install Rex on the computer, as `rex server install` does, so a non-interactive
login can run `rex` (the app also looks in `~/.local/bin`, `/usr/local/bin` and `/usr/bin`). A
non-interactive SSH login does not read the interactive shell's PATH. On macOS the Rex app keeps the
server under `~/Library/Application Support/com.superlogical.rex/RexServer/`, so link it into one of
those folders through `Versions/Current`, which stays valid across updates:

```sh
mkdir -p ~/.local/bin
ln -s "$HOME/Library/Application Support/com.superlogical.rex/RexServer/Versions/Current/Rex Server.app/Contents/MacOS/rex" ~/.local/bin/rex
```

Nothing has to be opened: the app reaches the server through the machine's own SSH daemon. How the
transport works is described in [docs/design/ssh-hosts.md](docs/design/ssh-hosts.md).

## Use the app

1. **Add a host.** The **Add host** row under the list, or Settings › Remote hosts. A name and an
   address is all it takes:
   - `192.0.2.10` - plaintext on port 7297
   - `192.0.2.10:7300` - another port
   - `my-mac.tail1234.ts.net` or a `100.x` address - through Tailscale, on 443 with TLS
   - `ssh://192.0.2.10` or `ssh://my-mac.tail1234.ts.net` - through that machine's SSH daemon;
     type the account and a password or a private key, and the first connection asks you to
     confirm its host key

   The line under the field shows how the app will connect.

   **Other addresses.** One machine can be reached at more than one address, such as its LAN
   address and its tailnet name. Under the address, **Other addresses** lists them in the order to
   try. When the host's own address cannot be reached, the next one is tried at once; a wrong
   password, a different host key or a refusal from Rex does not move on, because another address
   of the same machine would answer the same. An SSH host's other addresses must show the host
   key trusted for the host, and a host on Rex's port is only dialed on Rex's port. The address
   that connected is tried first for half an hour, and the host's row says when it is not the
   host's own. **Test connection** checks each address too.

   **Or scan the computer.** In the dialog, **Pair via QR Code** opens the camera. On the computer,
   Rex shows the code under Settings › Server › Pair from Another Device (or `rex server tailscale
   pair`). It holds only the computer's tailnet address, never a credential; the app puts it in
   the address field for you to check and save. The phone must use the same Tailscale network.
2. **For a tailnet host, sign in to Tailscale.** Settings › General › Tailscale, give the phone a node name and
   tap **Sign in**. The app opens the sign-in page once; after that the node starts with the app. If
   Rex limits access to one Tailscale account, sign in with the account the computer uses.
   You can also enter a custom control server URL, such as for a self-hosted Headscale server.
3. **Open a tab.** Tap a tab on the home screen. The plus beside a session opens New tab: a blank tab
   or one of the host's launch templates; the host's menu starts a new session.
4. **In the terminal:**
   - Tap the pane to type. Drag to scroll back, pinch to change the font size, long-press to
     select, or long-press a link to open it. A pinch sizes that tab only; **⋮ → Text size** steps
     it with − and + and resets it, and Settings → Terminal sets the size new tabs start at.
   - For more room, double-tap the pane or choose Full screen in the menu: the top bar, the key bar and
     the phone's status and navigation bars go away (swipe from the edge to see the phone's bars for a
     moment). The corner button, another double tap or Back brings them back. Settings › Keyboard ›
     Terminal controls sets what a tap, a double tap and a long press do, and how long each takes.
   - Scroll the wide pill to reach more keys. Tap a modifier for the next key, twice quickly to lock it, and
     once again to release it. Hold Return for Shift+Enter. Hold `ctrl` and slide to a chord, or hold `Tab` and
     slide to `S-Tab`, `C-Tab` or `C-S-Tab`. Locked Shift applies to all repeated arrows; one-shot Shift applies only to the first.
   - The tabs button in the header opens the session's tab grid; the session name opens the list
     of sessions.
   - Swipe left or right, or use the bar under the pane, to move between the panes of a split.
   - The menu holds Find, Send a file, Paste, Split below, Rename session and End session. The `+` beside
     the pane bar splits the pane you are on to its right; a long press on a pane pill renames or
     closes that pane.
5. **On the home screen,** the chips under the top edge pick the list: All is every host with its
   sessions and tabs; Activity lists what the programs on connected hosts report, by priority or
   by session (Include idle tabs adds the quiet ones); Needs you keeps what is blocked, failed or
   done and not seen yet; Working keeps what is running. A row names its state in colour and in
   words. Press and hold a tab for its sheet: Open, Rename, Mark as seen (undone from the message
   that follows), Status details, which you can copy, Approve, Deny, Reply and Interrupt for a
   program that waits or works, Move up and Move down in its session, and Close tab. Press and hold
   a session for its own: Open, New tab, Rename, Collapse, Mark all as seen, Move up and Move down
   in Rex's order, and End session. Rename has an Automatic name that gives back the name Rex
   chose. Managing does not attach the session, so a desktop showing it keeps its sizes; an action
   that fails says so with a Retry. The ⋮ beside the search and filter holds Expand all, Collapse
   all, Mark all as seen, Connect all and Disconnect all. Search filters hosts, sessions and tabs.
6. **Background alerts:** Settings › Background and notifications, and allow notifications. Its
   switches choose what to be told about, and its checklist shows what Android lets the app do in
   the background, with a Fix for each. A quiet notification shows while the app watches; its
   **Stop** turns alerts off. Alerts stay on after the app is swiped away, and come back, with the
   hosts that were connected, after Android restarts the app or the phone reboots. Settings ›
   General › Background connections sets each host to stay connected, to be always connected, or to
   be let go a minute after you leave. Android's battery saving can delay an alert; when it stops
   background mode, Settings says so.

## Reporting a problem

The app keeps the last few hours of its own log on the phone, so a problem can be reported after it
happened.

1. **Settings › Developer.** The line says `Off` while the app only keeps its last few hours, and
   `Recording` while a recording runs.
2. If the problem already happened, tap **Share report** and attach the file to an issue. If it only
   shows up while you use the app, tap **Start recording**, reproduce it, then come back and tap
   **Stop and share**.
3. **Review report** shows the end of the report as it will be sent, so you can read it first.
4. **Open an issue** copies the same report and opens the issue page: paste it, say what you were
   doing, and attach the file if you shared one.

The report holds the app version, the phone, your hosts, what the connection did, and the app's own
log - the last few hours, and a recording too if you made one. Addresses and host names become
`<hidden>`; tab titles, what a pane printed and what you typed are never in it. It is plain text, so
you can read it before you send it.

## How it works

- **Control.** One WebSocket to `/api/control` (`rex.control.v1`). The app subscribes to Rex's
  events, so a session's tabs, each program's status, its title and the shell's directory arrive
  as they change; nothing is polled. Calls run side by side; typed input has its own queue, so
  keys reach the program in the order they were pressed.
- **The pane.** A second WebSocket to `/api/data` (`rex.data.terminal.v1`) carries a `GHOSTSNP`
  snapshot of the terminal, then its output. A dropped stream resumes from the last byte; an idle
  pane costs no traffic.
- **Ownership.** The phone owns only the pane on its screen, with `session.own_block`, so Rex
  applies the phone's size to it. Moving between tabs and panes is local to the phone: Rex's
  active tab stays the desktop's. When the desktop takes the shown pane, the phone takes it back,
  waiting longer each time the desk insists. A released pane stays the desk's until Take over.
- **SSH.** Each HTTP or WebSocket connection is an SSH exec channel running
  `rex __internal dial-stdio`, which joins its input and output to Rex's own Unix socket on that
  machine. The app pins the host key it saw, compares it on every connection, and a changed key
  stops retrying until you confirm the new one. The host is dialed directly, or through the
  built-in Tailscale node when its address is on the tailnet.
- **Tailscale.** The node is the official `tailscale.com/tsnet` library running in userspace,
  with a SOCKS5 proxy on loopback in front of it; only the app's own connections use it. The node's UDP is bound to the phone's Wi-Fi or mobile
  network, around a proxy VPN such as Clash when the VPN allows apps to bypass it, so a direct
  path can form. The home screen shows the path to each tailnet host - direct, peer relay or
  DERP - with its round trip; tap it to measure again.
- **Netbird.** Netbird's embeddable client, the `netbird` package of the `tailnet/` module, runs the
  same way, behind the same loopback SOCKS5 proxy. It adds about 30 MB to the APK, so it is built
  only with `REXPOCKET_NETBIRD=1 tools/build-tailnet.sh` (Gradle runs it for
  `-Prexpocket.netbird=true`), into `app/libs/tailnet-netbird.aar`, and the default library is
  unchanged. The default build offers Netbird through the add-on instead: `REXPOCKET_NETBIRD=addon
  tools/build-tailnet.sh` writes the add-on's library, `netbirdaddon/libs/tailnet-netbird-addon.aar`,
  and `./gradlew :netbirdaddon:assembleDebug` builds the add-on, signed with the same key. The add-on
  runs the node in its own app with no proxy: RexPocket binds it through a service only an app signed
  with its key may bind, and each connection is a socket the add-on hands over. See
  [docs/design/netbird-addon.md](docs/design/netbird-addon.md).

### A faster tailnet path

From mobile data to a computer behind a home router, Tailscale often falls back to a DERP relay
abroad, and every round trip costs a few hundred milliseconds. Either make the computer reachable
(UPnP or NAT-PMP on the router, or a port forward for its Tailscale UDP port), or run your own
DERP server or peer relay close to you and add it to the tailnet. The app follows without a
change.

## Build

Requires JDK 17, the Android SDK (platform 36) with an NDK, and python3 with curl. The unit tests
(`:app:testDebugUnitTest`) also need a JDK 21, which Gradle finds among those installed or through
`JAVA_HOME_21_X64`: the Android 15 the screen tests run on under Robolectric does not run on 17.

```sh
./gradlew :core:test :app:assembleDebug
```

Every push to `master` and every pull request runs
[.github/workflows/ci.yml](.github/workflows/ci.yml): the unit tests, lint, a debug build, the
16 KB alignment check and the Go tests in `tailnet/`.

The APK lands in `app/build/outputs/apk/debug/`; `:app:assembleRelease` builds one signed with the
release key (see Releasing below). Builds are arm64-v8a only. The terminal is the official libghostty-vt, built from the
Ghostty revision pinned in [native/ghostty/source.json](native/ghostty/source.json) by
[tools/build-ghostty.py](tools/build-ghostty.py), which Gradle runs; the first build downloads Zig
and the Ghostty source, checked against their pinned checksums. To move to a newer Ghostty, change
the revision and checksum there. `app/libs/tailnet.aar` - the Go module in `tailnet/`, around
`tailscale.com` at the version its `go.mod` pins - is not checked in: Gradle builds it with
[tools/build-tailnet.sh](tools/build-tailnet.sh), so a build needs Go. The integration
tests in `core` run against a Rex on `127.0.0.1:7297` (set `REX_TEST_HOST` / `REX_TEST_PORT`) and
are skipped without one. The SSH test runs only when `REX_SSH_HOST` and `REX_SSH_USER` name a
machine and `REX_SSH_KEY` or `REX_SSH_PASSWORD` gives a credential; `REX_SSH_PORT`,
`REX_SSH_HOST_KEY`, `REX_SSH_KEY_PASSPHRASE` and `REX_SSH_SOCKS` are optional.

### Releasing

The app updates itself from its GitHub releases, and Android only installs an update signed by the
same key as the installed app - or, once the key has been rotated, by a key that descends from it
(see [Rotating the signing key](#rotating-the-signing-key)). So **every release is signed with the
same key, whatever computer builds it**; a release signed with another key cannot be installed over
the last, only after uninstalling, which erases the app's hosts and tailnet login.

1. Tell Gradle where the release key is, in the untracked `local.properties` (or as Gradle properties or
   environment variables). A relative path is from the project root:
   ```properties
   REXPOCKET_KEYSTORE=release.keystore
   REXPOCKET_KEYSTORE_PASSWORD=...
   REXPOCKET_KEY_ALIAS=...
   REXPOCKET_KEY_PASSWORD=...
   ```
2. Raise `versionCode` and `versionName` in `app/build.gradle.kts`, and commit it as
   `build: release <version>`.
3. Push the tag: `git tag v<version> && git push origin v<version>`. The `Release` workflow builds
   and signs the APK on GitHub and publishes the GitHub release with `RexPocket-<version>.apk`
   attached; the release notes are the body of the release commit. A version with a pre-release part
   (`-alpha1`, `-beta2`, `-rc1`) is marked a pre-release, which is what keeps an installed finished
   build away from it. Do not replace the APK of a published release - a new fix is a new version,
   and the workflow stops when the tag already has a release; a manual run with `replace` set is the
   only way past that.
4. The workflow takes the key from the repository secrets, set once in Settings → Secrets and
   variables → Actions: `REXPOCKET_KEYSTORE_BASE64` (the keystore file, base64-encoded),
   `REXPOCKET_KEYSTORE_PASSWORD`, `REXPOCKET_KEY_ALIAS` and `REXPOCKET_KEY_PASSWORD`, plus a
   `REXPOCKET_CERT_SHA256` variable holding the certificate's SHA-256. It refuses a tag that
   disagrees with `versionName`, and refuses to publish an APK that Android 9 and up do not verify
   against that certificate - the same one, or, after a rotation, the end of the lineage that
   starts at it. A release cannot go out with a key that will not install over the last one.
   Building a release on your own computer still works as in step 1.

### Rotating the signing key

The published releases are signed with a debug identity (`CN=Android Debug`), which is what Play
Protect warns about. A new release key can take over without asking anyone to reinstall through an
APK Signature Scheme v3 signing lineage: `minSdk` is 28, so every device verifies the v3 scheme
alone, the new key signs it, and the lineage in that block proves the new key descends from the old
one - the installed app reads it and updates.

1. Generate the new key and keep it somewhere safe:
   ```sh
   keytool -genkeypair -keystore release-new.keystore -alias rexpocket -keyalg RSA -keysize 4096 \
     -validity 10000 -dname "CN=RexPocket, O=RexPocket, C=JP"
   ```
2. Record the lineage from the key the published releases use to the new one:
   ```sh
   apksigner rotate --out lineage.bin \
     --old-signer --ks release.keystore --ks-key-alias ... \
     --new-signer --ks release-new.keystore --ks-key-alias ...
   ```
3. In Settings → Secrets and variables → Actions: replace `REXPOCKET_KEYSTORE_BASE64`,
   `REXPOCKET_KEYSTORE_PASSWORD`, `REXPOCKET_KEY_ALIAS` and `REXPOCKET_KEY_PASSWORD` with the new
   key's; add the lineage as `REXPOCKET_SIGNING_LINEAGE_BASE64` (`base64 < lineage.bin`); and add a
   `REXPOCKET_ROTATED_CERT_SHA256` variable holding the new certificate's SHA-256
   (`keytool -list -v` prints it). Leave `REXPOCKET_CERT_SHA256` on the old certificate: after the
   rotation it is the root of the lineage.
4. Release as usual. The workflow signs the v3 scheme with the new key and the lineage, and refuses
   to publish unless the lineage starts at `REXPOCKET_CERT_SHA256`, ends at
   `REXPOCKET_ROTATED_CERT_SHA256`, and Android 9 and up verify the new certificate.
   [tools/check-signing-lineage.sh](tools/check-signing-lineage.sh) runs the whole chain with
   throwaway keys, without a release.

The lineage stays for every release after this one. Dropping it would leave the devices that took
this release signed by the new key and the ones that did not signed by the old one, and no later APK
installs on both; the workflow refuses such a release for as long as `REXPOCKET_ROTATED_CERT_SHA256`
is set, which is why that variable stays as well. Do not put the rotation into a release that is
already published either (the workflow's `replace`): the same tag would then hand out two different
signatures.

Android 9 and up verify the v3 scheme alone, so the old keystore is no longer needed in CI: the
workflow signs with the new key and the lineage, with v1 and v2 off (`apksigner` would only sign
those with the oldest signer anyway). A future rotation extends `lineage.bin` from the active key
(`apksigner rotate --in lineage.bin --old-signer <current active key> --new-signer <next key>`), so
it does not need the old keystore either; keeping an offline backup of the old keystore is still
prudent.

A release built on your own computer (`./gradlew :app:assembleRelease`, step 1 above) is signed with
`REXPOCKET_KEYSTORE` alone, so from this release on the workflow's signature is the one to publish;
sign by hand with the same `apksigner sign` line if you need to.

## Acknowledgements

- [Rex](https://rex.app), by [Superlogical](https://superlogical.com) - the multiplexer, its API and
  its session model.
- [Ghostty](https://ghostty.org), by Mitchell Hashimoto and contributors, MIT - the terminal
  emulator: the app builds its official libghostty-vt library, license in `app/src/main/assets/licenses/Ghostty-MIT.txt`.
- [Tailscale](https://github.com/tailscale/tailscale), by Tailscale Inc. and contributors, BSD-3-Clause -
  the tsnet library the app's Tailscale node is.
- [JSch](https://github.com/mwiede/jsch), by JCraft, Inc. and contributors, Revised BSD - the SSH
  client. [eddsa](https://github.com/str4d/ed25519-java), by Str4d and contributors, CC0 - the
  Ed25519 implementation Android's own security providers do not give JSch.
- [Material Symbols](https://github.com/google/material-design-icons) (Rounded), by Google, Apache
  License 2.0 - the interface icons. The program marks are the app's own drawings, not the
  products' logos.
