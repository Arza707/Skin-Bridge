<p align="center">
  <img src="src/main/resources/assets/skinbridge/icon.png" alt="SkinBridge icon" width="128">
</p>

<h1 align="center">SkinBridge</h1>

SkinBridge transfers selected player skins and capes through a Fabric server to participating clients. It targets Minecraft Java Edition 26.3.

## The problem

Different launchers can authenticate players and retrieve their skins from different services. As a result, players using SKlauncher, TLauncher, and official Minecraft may not see one another's custom skins when they play together.

SkinBridge bridges these skin sources. Players choose or capture a skin from a supported provider, and SkinBridge shares that texture through the server with participating clients, allowing players on different launchers to see one another's skins. Capes can be shared as well.

## SkinBridge's approach

SkinBridge connects skin sources across launcher ecosystems. Players can choose a supported provider and account name, or capture the skin and cape exposed by their current launcher profile. SkinBridge then shares the selected textures through a Fabric server with participating clients, so players using different launchers can see one another's selected skins.

SkinBridge must be installed on the server and on each client that should display bridged textures. It does not scrape private launcher files or replace the launcher's authentication system.

## Requirements

- Java 25
- Fabric Loader 0.20.1 or newer
- Fabric API 0.167.0+26.3 or newer
- SkinBridge installed on the server and every client that should display bridged textures
- Mod Menu is optional; without it, use `/skinbridge gui`

Clients without SkinBridge cannot see bridged textures. The server keeps active skin/cape data in memory until it stops.

## Settings and defaults

Open SkinBridge from the mod list's **Settings** button when Mod Menu is installed, or run:

```text
/skinbridge gui
```

On first use, SkinBridge defaults to **Current client** and automatically applies the textures exposed by the launcher's authenticated profile. This can work with SKlauncher, TLauncher, Legacy Launcher, Salwyrr, Polly MC, ATLauncher, Crystal Launcher, Pojav, LittleSkin, and other launchers/services that provide a normal Authlib `textures` property. It does not scrape launcher files or websites. If the launcher does not expose a skin property, use a supported username provider or publish a public PNG manually.

The settings screen is split into **Skin**, **Cape**, and **Presets** sections and adapts its panel and controls to the game window size. Each section's **Done** button appears directly after its controls. In the Skin section, **Reset to default** removes the bridged skin override, resets the source to Current client, clears the username, and enables auto-apply without changing the talkback preference or cape. The Cape section's **Reset** sets the source to Current client, clears the username, and enables cape use. The Skin section also includes a toggle for SkinBridge chat notifications. Settings, the last applied local skin, and up to 10 named skin/cape presets are stored locally in `config/skinbridge.json`. On join, the saved skin is restored when auto-apply is enabled. Add presets by name, click one in the list to select it, then use **Apply** or **Delete**; scroll the list when needed (a scrollbar appears when there are more presets than fit).

## Supported skin providers

SkinBridge supports selecting skins by account name from these providers:

- **SKlauncher** — skins hosted by SKmedix.
- **TLauncher** — TLauncher profile skins.
- **Minecraft Original** — official Mojang/Minecraft profile skins.
- **Ely.by** — Ely.by account skins.
- **LittleSkin** — LittleSkin account skins.

The **Current client** source can also capture the skin exposed by your active launcher profile.

## Commands

Show the in-game command guide:

```text
/skinbridge help
```

The root `/skinbridge` command also opens this guide.

Choose a skin source for your player. Omitting the username uses your current in-game name:

```text
/skinbridge source current
/skinbridge source sklauncher [username]
/skinbridge source tlauncher [username]
/skinbridge source original [username]
/skinbridge source elyby [username]
/skinbridge source littleskin [username]
```

`current` captures the texture property from your local launcher profile. SKlauncher uses SKmedix's profile service; TLauncher uses its profile endpoint and username-based PNG fallback; `original` uses Mojang's profile services; Ely.by uses its documented skins API; LittleSkin uses its Yggdrasil profile and session APIs.

If a lookup succeeds but the selected account has no skin, SkinBridge leaves the currently active skin unchanged.

Choose or disable a cape independently:

```text
/skinbridge cape current
/skinbridge cape original [username]
/skinbridge cape tlauncher [username]
/skinbridge cape elyby [username]
/skinbridge cape littleskin [username]
/skinbridge cape off
/skinbridge cape reset
```

`cape off` hides the cape for SkinBridge clients. `cape reset` removes the override and uses the normal game-profile cape, if available.

Refresh a provider lookup, bypassing SkinBridge's five-minute provider cache:

```text
/skinbridge refresh skin tlauncher [username]
/skinbridge refresh cape original [username]
/skinbridge refresh skin current
```

The server stores active textures in memory and sends them to joining SkinBridge clients; it does not re-download textures for every player join. Provider lookups are cached for five minutes, including not-found results.

To clear both bridged overrides and return to the normal profile textures:

```text
/skinbridge reset
```

To publish a public skin image manually:

```text
/skinbridge publish wide https://example.com/skin.png
/skinbridge publish slim https://example.com/skin.png
```

The URL must use HTTPS and return a valid 64x64 or 64x32 skin PNG.

## Operator control

Operators with game-master permission can select a skin source for an online player. The `/skinbridge admin` option is shown in client command suggestions and help only when the player has operator permission:

```text
/skinbridge admin skin <player> <provider> [accountName]
```

For example: `/skinbridge admin skin Alex tlauncher Alex`. The target player can later change or reset their own skin; operator selections are not locked.

## Limits and notes

- Skin and cape PNGs must be 64x64 or 64x32 and no larger than 128 KiB.
- The server limits changes to one per five seconds for each player and texture type, and stores at most 256 skins and 256 cape overrides.
- The server needs outbound HTTPS access to providers for username lookups.
- SkinBridge does not change Minecraft's global mipmap setting; block and terrain mipmaps remain controlled by video settings.

## Build

```text
.\gradlew.bat build
```

The wrapper uses Gradle 9.8.2; Fabric Loom 1.19.6 requires Gradle 9.8 or newer.

## GitHub and Modrinth releases

The GitHub Actions workflow at `.github/workflows/publish.yml` builds and publishes the mod whenever a GitHub Release is published. It takes the mod version from the release tag (with an optional `v` prefix), reads Minecraft and minimum Fabric Loader versions from `gradle.properties`, runs the build and tests, and uses the GitHub Release description as the Modrinth changelog. The same JAR is attached to GitHub Releases and uploaded to Modrinth with this filename pattern: `SkinBridge-fabric-<minecraft-version>-<release-version>.jar` (for example, `SkinBridge-fabric-26.3-1.0.0.jar`).

Configure these values in the GitHub repository to also publish to Modrinth:

- Repository variable `MODRINTH_PROJECT_ID`: the Modrinth project ID.
- Repository secret `MODRINTH_TOKEN`: a Modrinth token with permission to create project versions.

If `MODRINTH_PROJECT_ID` is not set, the workflow still attaches the JAR to the GitHub Release and skips the Modrinth upload. Create a GitHub Release with a tag such as `v1.0.1`. Stable releases are published as `release`; GitHub prereleases are published as `beta`.

## License

MIT License

Copyright (c) 2026 Arza707

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
