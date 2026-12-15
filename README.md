# VanishWatch

A client-side Fabric mod for Minecraft **26.2**. It warns you in your own chat (nobody else sees it, and it is not sent to the server) when:

- **RED:** a player vanishes from the tab list but is still on the server.
- **YELLOW:** a player teleports to within 150 blocks of you.
- **YELLOW:** a player enters your render distance (within 150 blocks).

It only reads data your client already has (tab list, chat, entity positions). It adds no packets and has no mixins and no rendering code, so it does not interfere with Sodium or any chunk-loading mod. It does not need to be installed on the server.

> Some servers forbid client mods that give information advantages. Check your server's rules.

---

## Vanish mod support (new in 1.1.0)

The [Vanish](https://modrinth.com/mod/vanish) mod (`/vanish`) hides a player completely: it removes them from the tab list, sends a fake "left the game" message and never sends their entity to other players. A client-only mod cannot tell that from a real logout, so the client alerts below **cannot** catch it. Only the server knows.

So VanishWatch now also has a small **server part** that switches on by itself when Vanish is installed on the same server. Install `vanishwatch-1.1.0.jar` on the server (next to Vanish) and you get:

- **RED** `X used /vanish and is now hidden.` and **GREEN** `X turned vanish off and is visible again.`
- **YELLOW** `Vanished player X is N blocks from you.` when a vanished player gets within `nearbyDistance` blocks (same dimension).

Alerts go to the names listed in `recipients` in `config/vanishwatch-server.json` on the server. **The list is empty by default, so nobody is alerted until you add your username** (restart the server after editing). Recipients do not need the mod on their client; the alerts are normal chat messages.

Other options in that file: `ignoredVanishers`, `announceVanish`, `announceNearby`, `nearbyDistance` (default 64), `checkIntervalTicks`, `nearbyCooldownSeconds`, `alertRecipientsWhoCanSeeVanished`.

If you only play on someone else's server and cannot install mods there, this part cannot work: the server never tells your client that a vanished player exists.

The Vanish jar in `libs/` is only used to compile against. Minecraft version: the Vanish build included targets **26.4**, so set `minecraft_version`, `fabric_api_version` and the other versions in `gradle.properties` to match 26.4 (numbers at https://fabricmc.net/develop).

---

## 1. Build it

This project was written without being able to compile it (see "If the build fails" at the bottom), so please read that section if you get errors.

**You need:**

- **JDK 25** (Minecraft 26.2 requires Java 25)
- **Gradle 9.x** to create the wrapper once (or copy the `gradlew`, `gradlew.bat` and `gradle/` folder from the official [fabric-example-mod](https://github.com/FabricMC/fabric-example-mod), 26.2 branch, into this folder)

**Steps:**

1. Open a terminal in the `vanishwatch` folder.
2. If you don't have `gradlew` yet, run: `gradle wrapper --gradle-version 9.5.1`
3. Build: `./gradlew build` (Windows: `gradlew.bat build`)
4. The mod is `build/libs/vanishwatch-1.1.0.jar`. Ignore the `-sources` jar.

The versions in `gradle.properties` (Loader 0.20.1, Loom 1.19-SNAPSHOT, Fabric API 0.161.0+26.2) come from the official 26.2 example mod. If Gradle says one doesn't exist, take the current numbers from https://fabricmc.net/develop and edit that file.

### Or: let GitHub build the jar for you (no Java or Gradle needed)

1. Create a free GitHub account and a **new repository** (private is fine).
2. Upload the contents of this folder to it, including the hidden `.github` folder. On the repository page choose "Add file", then "Upload files", and drag everything in. If your file manager hides `.github`, turn on "show hidden files" first.
3. Open the repository's **Actions** tab. The "Build mod jar" workflow starts by itself after the upload (or press "Run workflow").
4. After about 2 minutes, open the finished run and download **vanishwatch-jar** from the "Artifacts" section at the bottom. It is a zip containing `vanishwatch-1.1.0.jar`; unzip it.
5. If the run shows a red X, open it and copy the error text. It is the same as a local compiler error (see "If the build fails" below).

## 2. Install it

1. Install Fabric Loader for 26.2 (0.19.3 or newer) and Java 25.
2. Put these in `.minecraft/mods/`:
   - `vanishwatch-1.1.0.jar`
   - Fabric API for 26.2
   - Sodium (or whatever else you use)
3. Start the game with the Fabric profile.

## 3. Commands

All commands are client-side, so the server never sees them.

| Command | What it does |
|---|---|
| `/vanishwatch status` | Shows all current settings (also just `/vanishwatch`) |
| `/vanishwatch alerts toggle` | Turns the RED vanish alerts on or off |
| `/vanishwatch teleport toggle` | Turns the YELLOW alerts (teleport + render distance) on or off |
| `/vanishwatch set teleport_distance <blocks>` | Yellow alerts only fire within this distance of you (default 150) |
| `/vanishwatch set jump_threshold <blocks>` | How far a player must move in 4 ticks to count as a teleport (default 10) |
| `/vanishwatch whitelist <player>` | Adds the player to the whitelist; run it again to remove them. Whitelisted players never trigger any alert |
| `/vanishwatch whitelist` | Lists the whitelist |

Everything is **on by default**. Settings are saved in `config/vanishwatch.json`. You can also edit that file by hand (restart the game afterwards), which is the only way to change two extra options:

- `confirmationSeconds` (default 5): how long after a leave message the mod keeps checking if the player is still connected
- `leaveKeywords`: see "Custom leave messages" below

## 4. What triggers each alert

**RED, in priority over yellow**

1. A player disappears from the tab list and **no leave message** arrives within 1 second. The alert says they vanished without leaving.
2. A leave message arrives **but within the 5 second window** the player is still in your world (their entity is still there after 1 second) or they reappear in the tab list. The alert says they sent a leave message but are still connected.
3. A normal disconnect (leave message, entity gone, not back in the tab list) stays silent.

**YELLOW**

- Teleport: a player moves 10+ blocks (jump threshold) within 4 ticks and ends up within 150 blocks (teleport distance) of you.
- Render distance: a player entity appears in your world within 150 blocks of you. Your client cannot tell a teleport from outside your view range apart from someone simply walking into range, so both show as "entered your render distance".

**Priority rules**

- In any tick, red messages are shown before yellow ones.
- A player with a pending or recent red alert never also gets a yellow alert.
- Whitelisted players are ignored everywhere.

## 5. Limits you should know about

- **The mod can only see what your client receives.** If a vanished player is outside your tracking range, there is no way to prove they are still connected. In that case you only get a red alert when **no** leave message was sent (rule 1). A fake leave message from a vanish plugin from far away looks identical to a real disconnect.
- **Teleports and arrivals are only seen inside the server's tracking range** (roughly the server's view distance), even if your teleport distance is set higher.
- **Tab list plugins** that hide or reorder players (for example per-world or per-group tab lists) can cause false red alerts. Whitelist those players, or turn the alerts off with `/vanishwatch alerts toggle`.
- **Elytra with fireworks, riptide and similar fast movement** can look like a teleport at a 10 block threshold. If a nearby player keeps triggering yellow alerts, raise it, for example `/vanishwatch set jump_threshold 20`.
- **Custom leave messages.** The mod recognises vanilla "left the game" messages and any short chat line that contains the player's name plus a word from `leaveKeywords` (default: left, quit, disconnect, logged out, logout, `[-]`, an arrow, a `«`). If your server uses another style (say `Steve has gone offline`), add a word from it to `leaveKeywords` in the config. Otherwise every normal disconnect would show as a red alert.
- **Quick relogs.** If a player leaves and a "joined" message for them arrives inside the 5 second window, it is treated as a relog, not a vanish.
- **Things the mod deliberately ignores** to avoid false alarms:
  - the first 5 seconds after joining a server (tab list) and 3 seconds after joining or changing dimension (entities)
  - several players leaving the tab list in the same tick (server switch or tab reload)
  - "entered render distance" alerts for 3 seconds after you teleport 30+ blocks yourself
  - a maximum of 5 yellow messages per tick, then "...and N more"
  - the same player triggering the same kind of yellow alert again within a few seconds

## 6. If the build fails

I wrote this against the published Fabric 26.x docs and the official Mojang names, but could not compile it, so a method name may be slightly off for 26.2. These are the calls most likely to have changed. Search for them in an IDE and let it suggest the current name:

- `Watcher.java`: `PlayerInfo.getProfile().id()` / `.name()`, `ClientPacketListener.getOnlinePlayers()`, `ClientLevel.players()`, `getPlayerByUUID(...)`, `mc.player.displayClientMessage(Component, boolean)`
- `VanishWatchCommand.java`: `ClientCommands`, `FabricClientCommandSource.sendFeedback(...)`, `SharedSuggestionProvider.suggest(...)`
- `VanishWatchClient.java`: `ClientReceiveMessageEvents.GAME`, `ClientCommandRegistrationCallback`

Paste any compiler errors to Claude and they can be fixed quickly.
