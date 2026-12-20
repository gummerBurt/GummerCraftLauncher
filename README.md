<div align="center">

![GummerCraft - From Ukraine with love!](launcher/src/main/resources/com/skcraft/launcher/ui/frame/logo-en.png)

</div>

# GummerCraft Launcher

<div align="center">

**English** · **[Українська](README.uk.md)**

[![Version](https://img.shields.io/badge/dynamic/json?url=https%3A%2F%2Fcdn.gummer.cc%2Flauncher%2Finstall%2Frelease.json&query=%24.version&label=version&color=22b35e)](https://gummercraft.fun/en/launcher)
[![License: LGPL-3.0](https://img.shields.io/badge/license-LGPL--3.0-blue)](LICENSE.txt)
[![Platforms](https://img.shields.io/badge/platforms-Windows%20%7C%20Linux%20%7C%20Steam%20Deck%20%7C%20macOS-555)](https://gummercraft.fun/en/launcher)
[![UI: English / Ukrainian](https://img.shields.io/badge/UI-English%20%7C%20%D0%A3%D0%BA%D1%80%D0%B0%D1%97%D0%BD%D1%81%D1%8C%D0%BA%D0%B0-ffd500)](https://gummercraft.fun/en/launcher)

</div>

A free, open-source (LGPL-3.0) Minecraft launcher from Ukraine, made by the [GummerCraft](https://gummercraft.fun/en/launcher) project. No ads. Windows, Linux, Steam Deck and macOS. It installs any Minecraft version, Fabric, Quilt, Forge and NeoForge, Modrinth modpacks and mods, and the packs of our StalDayZ and GummerCraft servers. The interface is in English and Ukrainian.

**[Download for Windows](https://launch.gummercraft.fun/install/GummerCraft.exe)** (one file, Java included) · [portable zip](https://launch.gummercraft.fun/install/GummerCraft-portable.zip) · [Linux and Steam Deck](https://launch.gummercraft.fun/install/linux/GummerCraft-Linux.desktop) · [jar for macOS and Linux](https://launch.gummercraft.fun/install/jar) · [launcher page](https://gummercraft.fun/en/launcher) ([Steam Deck](https://gummercraft.fun/en/steamdeck), [Linux](https://gummercraft.fun/en/linux), [Mac](https://gummercraft.fun/en/mac))

| Main window (Liquid Glass) | Modrinth modpacks | Build window: FPS presets |
|---|---|---|
| ![GummerCraft Launcher main window](docs/images/launcher-en-main.png) | ![Modrinth modpacks in GummerCraft Launcher](docs/images/launcher-en-modrinth.png) | ![FPS presets in the Build window](docs/images/launcher-en-fps-presets.png) |

| Modrinth mods | Build window: find mods |
|---|---|
| ![Modrinth mods in GummerCraft Launcher](docs/images/launcher-en-mods.png) | ![Finding Modrinth mods for a build](docs/images/launcher-en-find-mods.png) |

## Features

**Game versions and mod loaders**
- Every Minecraft release from Mojang, snapshots and pre-releases of the next version, and a "museum" of the oldest versions: Classic, Infdev, Alpha, Beta, all the way down to rd-132211.
- Fabric (1.14+), Quilt, Forge (1.7.10+) and NeoForge (1.20.2+): the launcher installs the loader itself and prepares Forge and NeoForge the way the official installer does. The loader version can be changed.
- The right Java (8, 11, 16, 17, 21 or 25, Eclipse Temurin builds) is installed automatically for each game version. Settings show when a newer Java is available, with "Update" and "Roll back" buttons.
- Any number of installs of the same version, one-click copies of builds, and a custom name, icon and background for each build.

**Modrinth, mods and modpacks**
- One-click Modrinth modpacks with search and filters. Modpack updates with the authors' changelog and a way back to the previous version.
- Search and install mods, resource packs and shaders right in the Build window. Required dependencies are installed automatically, every file is checked against the Modrinth hash, and each mod shows whether it is client-side, server-side or needed on both.
- Update your mods one by one or with "Update all", from Modrinth and CurseForge. The old version of a mod is kept for 30 days: if the game starts crashing after an update, the mod goes back with one button.
- CurseForge modpacks: browse and install them on the CurseForge page, like Modrinth, or open a CurseForge `.zip`. Modrinth `.mrpack` works too. Mods whose authors allow downloads only from the CurseForge website are listed with a "Download" button, and the launcher picks the downloaded files up from your Downloads folder by itself.
- "Share build": a `.mrpack` file of a few kilobytes with mods from Modrinth and CurseForge saved as links, or a `.zip` with all the mods. Our launcher opens both, Prism too (it skips CurseForge mods from a `.mrpack`).
- Import builds from Prism Launcher, PolyMC, ATLauncher, CurseForge, the old Modrinth App, TLauncher, SKlauncher and the official Minecraft launcher (MultiMC and any other launcher: pick the folder by hand). Mods, settings, resource packs and shaders are moved over, worlds if you want.
- Mod sets in one click (comfort, map, shaders, ambience) picked for the build's loader and game version.
- Play with a friend: the launcher installs and sets up a mod for playing nearby or over the internet without port forwarding, even with a friend without a license.

**Helper: when something goes wrong**
- **Before launch** it checks the mods: a mod for the wrong loader or game version, the same mod twice, incompatible pairs, missing dependencies. It offers to find the right version on Modrinth, download the dependency or disable what is extra. Damaged or missing game files are downloaded again on their own.
- **After a crash** it reads the game log and explains the cause in plain words: the mod that killed the game, not enough memory, the graphics driver, the wrong Java or its arguments, a broken mod config, a damaged world, Cyrillic letters in the path, a file blocked by the antivirus. Next to it are buttons that fix it: disable the mod, download the missing one, reset the config, bring back the previous mod version.
- Support right from the launcher: a request becomes a chat with our team, the log and system details are attached automatically (if you tick the box).

**Performance**
- FPS presets "Weak PC", "Balanced" and "Pretty", with a recommendation for your PC's memory and graphics card and FPS mods from Modrinth (Sodium or Embeddium, FerriteCore, Entity Culling, ImmediatelyFast). "Restore game settings" undoes a preset.
- On PCs with two graphics cards the game runs on the discrete one by default, and a build can pick another. Memory and Java per build, with a recommendation by mod count and a tuned garbage collector for Minecraft 1.18+.
- Free disk space check before downloading. The first game install comes as a few large archives from our CDN that resume after a broken connection.

**Accounts and interface**
- Microsoft sign-in or an offline account with any nickname. Installed builds also start without internet.
- An optional GummerCraft account: skins for our servers and a player page with statistics. Since 1.43.11 owners of Minecraft can sign in to it with Microsoft, without a password.
- Three looks: Liquid Glass, Classic and Library. English or Ukrainian, switched with a flag without a restart.

**Platforms**
- Windows 7-11: a single `GummerCraft.exe` with Java inside (17 on Windows 10 and 11, 8 on Windows 7 and 8.1), no administrator rights needed. A portable zip is also available for Windows 10 and 11.
- Linux x86_64 and Steam Deck: the `GummerCraft-Linux.desktop` file installs the launcher with its own Java, without a terminal or root rights, and adds it to the applications menu. On SteamOS it is also added to the Steam library with GummerCraft artwork (cover, header, logo; the player's own artwork is left alone), so it starts from Game Mode, together with a gamepad layout that works both in the launcher and in the game (button table in [tools/linux](tools/linux/README.md)). Instructions and script: [tools/linux](tools/linux).
- macOS: a jar file, needs Java 8 or newer installed.
- On Linux and macOS the launcher turns on a light mode without blur and animations.
- The launcher updates itself: the new version is downloaded over HTTPS and checked against SHA-256.

## StalDayZ and GummerCraft

<div align="center">

![StalDayZ - Pripyat](docs/images/staldayz.jpg)

</div>

**[StalDayZ](https://staldayz.gummercraft.fun/)** is our Minecraft server inspired by S.T.A.L.K.E.R. and DayZ: the Exclusion Zone, looting, anomalies and artifacts, emissions, radiation, mutants, quests, trading and player bases. The launcher also has GummerCraft packs for different Minecraft versions.

You can join right from the launcher: pick the pack, press "Launch", and the launcher downloads all the mods it needs and keeps them updated. The server's online count is shown next to the pack, and the "Straight to server" box starts the game and joins the server at once.

## What's new in 1.46

**1.46:**

- **Community right in the launcher.** The new "Community" panel on the right has a general chat, who is online and who is in the game, friends and private messages. You can send emoji or your build to the chat, and other players install it with one click. The chat is shared with a channel in our Discord. Everyone can read it, and writing needs a GummerCraft account.
- **The Minecraft version of a build can be changed.** The new "Minecraft version" card in "Build settings" converts the build to another version together with its mods, settings, resource packs, shaders and worlds. Before that you can see which mods already support the new version, and one button takes you back to the old one.
- **Your own launcher design.** Open the editor with the palette in the corner of the build page or the F8 key and move the buttons, change their size, color, icons and font, add your own pictures, background and logo. The Neon, Pixels, Minimal and Dark themes turn on with one click, and your look can be saved as a preset or sent to a friend as a code or a file.
- **Folders for builds.** Create your own folders on the "Desktop", give them a color and an icon and drag builds into them. Builds can be arranged in your own order and can have a short note under the name.
- **A cozier "Desktop".** Your own background across the whole window, large or compact tiles and a "Recent" tile with the last launched builds. Builds you do not need now can be hidden, and the "Search builds" field finds a build by name, mod loader or game version.
- **Screenshots right in the launcher.** Flip through them with the arrow keys or the mouse wheel, copy one and send it to a friend in Discord or Telegram.
- **A world without its build.** Move a world from another launcher, a folder or a .zip archive. The launcher shows its version and suggests a build that can open it. All world backups from all builds are in one window, and each one can be restored into another build.
- **Import for those with many builds.** Search, filters and sorting, and builds you have moved before are marked "Already moved". The "latest release" build of SKlauncher and the official launcher can be moved too.
- **Simpler build settings.** RAM and the graphics card are picked with tiles, the icon and background are visible right away, and Java and JVM arguments are under "Advanced".
- **A smarter crash helper.** It sees two Xaero minimaps at once, RealTrainMod without NGTLib and Immersive Railroading without MixinBooter, and looks for a replacement for a problem mod on both Modrinth and CurseForge.
- **Mods for Vanilla (Rust).** The "Mods" window shows under every mod whether it works with your Horizon version. If a mod needs another mod, the launcher installs both.

**1.45.4 (hotfix):**

- **"Vanilla (Rust)" with mods.** When the launcher was opened from the downloaded file, Windows did not let the game read its mods. The launcher now reopens itself once, and the mods work.
- **Mod sets no longer break a build.** After each set the launcher checks that the build will start, downloads missing libraries and skips a mod that does not fit. "Shaders" and "FPS" on Forge 1.16.5-1.20.1 install Embeddium and Oculus again.
- **Crash window.** Buttons are in two columns with colors, and "Close" is separate.
- **Clearer crash help** when Windows blocks "Vanilla (Rust)", when it freezes or the graphics card is too old for it, when mods are made for a newer game, and when the game crashed twice in a row.
- **Faster start of big builds.** The account window no longer waits for the check of the whole build.

**1.45.3 (hotfix):**

- **"Vanilla (Rust)" on Mac and Linux with an old Java.** It no longer fails the signature check when the launcher runs on Java 8. On Windows 7 and 8.1, where Horizon cannot start, the section is hidden.
- **The GummerCraft server** is in the "Vanilla (Rust)" server list, like in regular Vanilla.
- **"Graphics API" in "Performance (FPS)"** for Minecraft 26.x (Vulkan or OpenGL), and a "Graphics settings" button in the Vulkan crash window.
- **A clear message** when an older modded game joined the server before it finished loading, with a "Join through the menu" button.
- **Ukrainian mod descriptions** no longer vanish until a restart; Mac text no longer overlaps; the "Classic" background no longer jumps.

**1.45.2 (hotfix):** "Vanilla (Rust)" installs from scratch again. On December 14 Mojang updated the 26.3 version file, and the first install ended with an error. The launcher now picks the version file Horizon knows.

**1.45.1:**

- **Minecraft in Rust.** New "Vanilla (Rust)" section: Horizon, an experimental third-party client for Minecraft 26.3, downloaded from its GitHub with a signature check. It has its own one-click mods, shaders and resource packs, and your GummerCraft skin works there too.
- **"Mods" button in every build with mods:** installed ones and search on Modrinth and CurseForge in a separate window. "Classic" got the "Mods" and "Helper" buttons next to "Build settings".
- **Mod descriptions in Ukrainian** in the Ukrainian launcher, marked as machine translation, with the original one click away.
- **More friends on screen** in the Friends tab, and a "My world" button that shows who can see your open world.
- **Every Mojang snapshot** in the Vanilla version list, grouped by version and year.
- **Smoother windows.** Lists and cards no longer jump after opening, running dots show where the launcher is loading something, and big builds no longer freeze it before the account choice.
- **Clear crash help** when the graphics driver does not give the game OpenGL, and no more false "game files are damaged" because of a logging error.

**1.45:**

- **Pick your mod loader version.** Any Forge, NeoForge, Fabric or Quilt version for your own build or a Modrinth and CurseForge modpack, in "Build settings" or before installing a new build. The helper checks your mods before the change, and the pack author's version is one button away.
- **OptiFine for shaders in Forge and NeoForge.** A tile in the Shaders tab opens the right file's page, and the launcher moves the downloaded file into the build.
- **April Fools and old vanilla versions** (Craftmine, Poisonous Potato and others, down to Classic) in the version list.
- **Undo mod updates** from the mod list and the crash window, checking that the other mods work with the restored version.
- **Checks before launch.** A damaged mod file and too little memory in Windows show up before the game starts. The helper looks for mods on both Modrinth and CurseForge, and support requests include the mod list.
- **"What's new".** After an update the launcher shows what changed.

**1.44.11 (hotfix):** The helper no longer replaces a mod with the very same file over and over, and it no longer breaks other mods while updating a dependency for one of them. It shows which mods don't get along instead. Builds on Forge 1.20.3 start. The game no longer asks for all of its memory at launch, which crashed it on PCs with a small page file. Crash help recognises a TaCZ failure on Forge 1.20.1 and a mod that needs Fabric Language Kotlin without declaring it. On Windows 7 the graphics card list shows graphics cards again, a build can be imported from a folder, and a support request no longer arrives without logs.

**1.44.10 (hotfix):** Clear crash help for a mod installed twice, a game file held by another program and a mod missing a class of another mod (instead of "game files are damaged"). The launcher warns when the previous game is still running and catches a game folder path Java cannot read before launch. "Play with a friend" works on 1.19 and 1.19.1 with e4mc, Kotlin For Forge 6.0.0 is no longer installed on Forge 1.21.11, and busy CurseForge requests are retried.

**1.44.9 (hotfix):** Clear crash help with a button for a damaged Fabric cache, a mod blocked by Smart App Control in Windows 11, a mod made for another version of the game, an old Intel HD graphics card and an incompatible mod hidden inside another mod. On PCs with up to 6 GB of RAM the memory slider starts at 1 GB. Mod sets no longer install a mod that clashes with the build, the helper downloads missing modpack files again, and a support request from the crash window carries the build that crashed.

**1.44.8 (hotfix):** CurseForge builds update like Modrinth builds. When Windows (Controlled folder access, OneDrive or an antivirus) does not let the launcher write, it says why right after start and can move the game to C:\GummerCraft. Clear help for Iris without Sodium, corrupted data from the server, a friend closing their world and too large data packets. Loading bars wherever the launcher loads something, and the launcher no longer opens under other windows.

**1.44.7 (hotfix):** The start splash closes before the launcher window opens. When an antivirus does not let Java start, the launcher names it, shows the folders to add to its exclusions and gives buttons for that. A more complete log for support.

**1.44.6 (hotfix):** A live status line and progress bar on the start splash. The crash helper names both mods when one breaks another, no longer blames Sodium by mistake, and recognizes a graphics driver hang on 26.x. Clear errors when DNS cannot find a server and when OneDrive refuses a write. "Play with a friend" knows whether you are on the same network and tells both sides right away if the build is set up only to play nearby.

**1.44.5 (hotfix):** Closing the game while it is still loading is no longer called a crash, the game no longer starts twice, and when Java closes right after the start the launcher shows why. Fewer false "missing mod" warnings, a warning about nicks with Cyrillic that new versions of Minecraft reject, and your character stays yours in worlds upgraded to 26.x.

**1.44.4 (hotfix):** No more acid colors in the launcher window on NVIDIA graphics: the "RTX Dynamic Vibrance" filter no longer touches the launcher (the window is drawn without Direct3D) and still works in games. Takes effect from the next launch after the update.


**1.44.1 (hotfix):** If an antivirus holds a freshly downloaded mod for a moment, the launcher tries a few more times instead of showing an error. If two mods change the same Sodium setting and the game crashes, the crash window names both and lets you turn off either one.

**1.44:** your GummerCraft skin is visible in singleplayer, in a friend's world and on servers without a license, on any version from 1.8; a server address with a comma, a Vulkan crash on 26.x and support requests without an old crash report.

**1.43.20 (hotfix):** "Forgot password?" without needless tickets: if there is no account with this nick yet, the launcher says so and offers to create it; if the launcher is already signed in to this account, a new password is set right away. Before a ticket the launcher asks our server whether you write from the same address the account was used from, so an admin does not ask for your IP address (the addresses themselves are shown to nobody). On Windows the launcher can be pinned to the taskbar.

**1.43.19 (hotfix):** On macOS in the Liquid Glass look the caption of the "Users: N" card is no longer cut to "Користува...": it gets a little smaller to fit.

**1.43.18 (hotfix):** A "Users: N" card on the home screen (one number from our server once per start, nothing about you is sent). Laptops with old discrete AMD cards (Radeon HD 7700M, R5/R7/R9 M, Radeon 520-640, FirePro) now run the game on the discrete card instead of the integrated Intel. A driver crash in shaders is named plainly in the crash window, with "Turn off shaders" and "Run on <graphics card>". "mipLevels must be at most" from a resource pack is explained, and a button lowers "Mipmap Levels".

**1.43.17 (hotfix):** A data folder with ";" or "!" in its name is refused (Java cannot start the game from there), and the crash window explains it and moves the game. Switching to a folder that already has GummerCraft data offers to delete the old copy and free the space. Fewer stutters right after start, and the labels in the settings no longer slide into place.

**1.43.16 (hotfix):** Badges are there from the first frame: the launcher checks the mods of all packs under the splash screen. The interface no longer jumps when data arrives: labels, buttons and lists keep their place. While Modrinth or CurseForge searches, grey placeholder cards and running dots show instead of the old results. The first search pages and the "Manage build" window are prepared in advance and open without delay.

**1.43.15 (hotfix):** RLCraft and other 1.12 packs with TickProfiler start again: the launcher places the libraries the mod can no longer download from the closed jcenter, checked by hash. The helper no longer loops on 1.12 packs over a mod description Forge 1.12 ignores, and says plainly when a fix is not possible. Faster start: mods of all packs are remembered between runs, so badges show at once.

**1.43.14 (hotfix):** Moving the game from the crash window or the "Windows does not let the launcher write" window now moves the packs, worlds, Java, account and settings along, so the launcher is never left empty. Smarter search: mods are found when the name is written together or with a typo ("IBEEditor" finds IBE Editor), name matches first, description matches below. A mod with no version for the build is still shown in "Find mods", greyed out, with the versions it exists for. Clearer texts.

**1.43.13 (hotfix):** Move the game to another folder or drive from the settings ("Data folder"): packs, worlds, Java, your account and settings move along, with progress and a Cancel button, and the old folder is deleted to free the space. A game that froze and was closed by Windows is shown as a freeze while loading or playing, not as an unknown crash.

**1.43.12 (hotfix):** Builds imported from TLauncher keep their mods and the right game version (TLauncher keeps them in `versions/<name>`). The "Play with a friend" mod e4all 2.5.5 and 2.6.0 crash Fabric 1.18-1.19.3 although Modrinth lists them as compatible: the launcher installs 2.3.0 there and replaces a broken one. When two mods contain the same library and Java refuses to start, the crash window names both and offers to turn one off. Builds with Luna (Otherworld and other Luna Pixel Studios packs) already have e4mc inside, so the helper no longer adds e4all on top.

**1.43.11 (hotfix):** Sign in to the GummerCraft account with Microsoft: whoever bought Minecraft can sign in to the GummerCraft or StalDayZ account without a password. Mojang checks the license, our server gets neither the password nor a Microsoft token, only the nickname and license id. An existing account with the same nickname is linked once with its old password. Starting the same build twice now asks first. A turned-off Windows page file is named as the cause of "Java could not get memory", with steps to turn it on. Crashes in the driver of old Intel HD 2000-4000 no longer advise updating the driver. When an antivirus does not let the launcher start programs, the error says so. Letting a friend in on a build set up to play nearby says the world is open only to your network.

**1.43.10 (hotfix):** The guilty mod when the crash report does not name it: the launcher finds the mod by the first line of the stack and offers to disable exactly that mod instead of "could not determine the cause". An empty settings file is no longer blamed for a crash without evidence and is no longer removed over and over if the mod itself creates it empty. When Windows ran out of memory (RAM and page file), the launcher says so instead of advising to lower the game memory or update the driver. If the settings ask for more memory than the computer has, the game gets RAM minus 2 GB for this launch.

**1.43.9 (hotfix):** Crashes in builds with Not Enough Crashes: with Not Enough Crashes the game shows its own error screen after a crash and then closes as if the player just quit. The launcher used to count that as a normal exit: no crash window, and the helper said "0 problems". Now such a crash is recognised by the report the game managed to save, and the launcher shows the crash window with the cause and buttons. If the report lists Minecraft itself first among the suspected mods, the launcher names the mod whose code crashed (for example, Perfect Plushie API inside Perfect Homestead Plushies), and "Disable" disables exactly that mod. Clearer texts: the advice about a mod made for a newer Java, an outdated graphics driver and a data folder without write access.

**1.43.8 (hotfix):** Fabric API is found again for builds with Sodium: the helper and the pre-launch check mixed up the version of a module inside Fabric API with the version of Fabric API itself. "Fix the build" works when the game folder is in OneDrive: a locked old snapshot is moved aside instead of stopping the fix and "Restore". A mod made for a newer Java: instead of reinstalling the same Java over and over, the launcher names the mod and the Java it needs, and "Run on Java N" installs it and runs the build on it from now on. The FPS preset no longer installs ImmediatelyFast into a build with OptiFine. Clearer crashes: the mod whose mixin failed to apply is named, mod pairs are recognised on Forge 1.20.1 too, and an outdated graphics driver checked by the game itself is shown with the card and both versions. A game that froze after the world was saved is no longer called a crash. A disconnect report from a server that is not ours explains that first and opens support only on a separate button. If Windows "Controlled folder access" stops the launcher from writing to its data folder, it says so right at start with the Windows protection and move buttons.

**1.43.7 (hotfix):** Faster online count and joining. The online count of GummerCraft and StalDayZ on the cards now comes from our website instead of every launcher pinging the servers through their DDoS protection. The count shows right away even when the protection is slow, and launchers no longer add load to joining the servers, so getting into the game should be faster.

**1.43.6 (hotfix):** The same build from a friend is not downloaded again: every build you send to a friend or export to a file gets its own id, and all its copies keep it, through invites, files and any number of friends. If a friend invites you with the same build and you already have it with the same mods, the launcher does not download it again and goes straight to waiting for the friend's world. If the friend added or removed a mod, it is a different build, and the launcher downloads it so you can join. This works when both of you have the new launcher. Clearer "The world is open": the friend invite now says to click "Join your friend": the launcher starts the build and joins the world by itself, no address needed. Copying the address is only for when the game is already running.

**1.43.5 (hotfix):** Exact dependency versions: if a mod needs not just "this or newer" version of another mod but a specific one (for example, Iris for Minecraft 1.20 needs exactly Sodium 0.5.3), the pre-launch check and the helper now see it and say which pair does not match instead of the game crashing. Before, the launcher only looked at the lowest version needed. Dependencies for all mods of the build: when the launcher downloads a missing mod, it takes the version that fits every mod of the build that needs it, not just the newest one. If there is no such version for this game, the launcher installs nothing and says which mod needs which version. A mod that did not hook into another mod: a crash where one mod's compatibility code does not fit the other mod's version (for example, an old Fancy World Animations with a new EntityCulling) is now named as a pair of mods on Fabric too, not a general "a mod could not load". If the first mod already has a newer version, the main button in the crash window updates exactly that mod and keeps the current version so you can restore it.

**1.43.4 (hotfix):** Any zip with a build: import now opens not only Modrinth and CurseForge modpacks but also zips without their description: a Prism Launcher or MultiMC export, an archive with a mods folder, and modpack server files. The launcher tells the game version and the loader from the mods themselves and does not copy files only the server needs (start scripts, server settings, installer). If the archive really has no build, the launcher says so instead of showing a technical error. Crashes the game could not record: if the game crashed while loading but Minecraft could not even write its crash report, the launcher used to treat it as a normal exit. Now it shows the crash window and says honestly that the real cause is hidden, with advice on what to do. Harmless mod warnings in such a log no longer give a false "files are damaged".

**1.43.3 (hotfix):** Incompatible mods on Minecraft 26.3 and in mods made for several loaders. If a mod is one file for Fabric and NeoForge (like Iris), the launcher now reads its version from the description for the build's own loader. Before, the pre-launch check and the helper missed that Sodium 0.9.3 does not work with Iris 1.11.7, and the game stopped on the NeoForge error screen. If such a crash already happened, the helper shows the pair even when both mods came with the modpack. Clearer crashes: instead of "The cause could not be found" the launcher names the incompatible pair from the NeoForge and Forge error screen and a graphics driver problem when the game gets no OpenGL at start (old graphics cards on Minecraft 26.x).

**1.43.2 (hotfix):** Desktop shortcut: on Windows the launcher offers once to put a GummerCraft shortcut on your desktop, so you do not have to look for it in Downloads. The same button is in "Launcher settings", "General". If GummerCraft is already on your desktop, the launcher does not ask. "Update all" right away: in "Build settings", "Mods" the "Update all" button is there from the first moment instead of popping up a second later and shifting the list. Fewer false "outdated" mods in Forge and NeoForge builds. Versions with a build tag (like KubeJS "2101.7.2-build.381") are no longer called older than "2101.7.2": Forge and NeoForge count them as newer, and the game starts with them.

**1.43.1 (hotfix):** Missing mod in Forge and NeoForge builds. The pre-launch check and the helper now see when a Forge or NeoForge mod lacks a required mod (for example, a mod needs GeckoLib and the build has none), and "Fix build" downloads it. Before, this was checked only in Fabric and Quilt builds, and the game crashed while loading with "Error loading mods". Mods bundled inside other mods (Kotlin for Forge, GeckoLib inside a mod) count too, so they cause no false "missing". Helper statistics: to make the helper wrong less often, the launcher anonymously tells us what the pre-launch check and the helper found, what you chose and how the game ended (reached the menu, mod error screen or crash). Mods are named only if they are on Modrinth or CurseForge, others are just "custom". No nickname, paths or file names. Turned off like the rest of the statistics with `off` in `stats-id.txt`, details in SECURITY.md.

**1.43.0:**

- **Build helper.** The wrench next to "Build settings": the helper checks your build (mods, loader, configs, game settings, Java, memory and disk space) and fixes what it finds with "Fix the build", and "Undo" rolls everything back in one click. If the build has a problem, "Launch" opens the helper first.
- **Also:** "Launch" delivers missing game files by itself instead of the "missing asset index" error; fewer false "outdated" mods; mod badges in "Manage build" show up right away; "Play with a friend" no longer opens the world to LAN after the account picker was closed.

**1.42.5 (hotfix):** Mod check before launch without false alarms on modpacks: mods installed by the modpack itself and not changed by you are no longer called wrong for the game version or loader, duplicates or incompatible with each other; the game version is counted the way Forge and NeoForge count it (in 1.21.1 mods marked for 1.21 fit too); in Forge builds mods made for Forge and NeoForge in one file are read from the Forge side. Modpack download shows the files being downloaded right now (up to 16 at once) and the speed. FPS mods and mod sets: the mods are named before, during and after installing. Friend avatars are ready before the list is shown. Linux: dropdown lists and menus open where they should.

**1.42.4 (hotfix):** Mod check before launch. Mods made as one file for several loaders (like CustomSkinLoader) are no longer called "a mod for fabric" in Forge and NeoForge builds.

**1.42.3 (hotfix):** "Account" window on Linux. The skin card on the left no longer overlaps the tiles on the right, and the "StalDayZ" and "GummerCraft" labels under the avatars are no longer cut off.

**1.42.2 (hotfix):** Account window tabs in a narrow window. In a narrow window the tabs first get tighter, and if they still do not fit, they move to a second row. Before, the last tabs ("Messages") were cut off on the right.

**1.42.1 (hotfix):** "Invite to play" opens again. In 1.42.0 the "Invite to play" button next to a friend, "Choose friends" and the windows about a build from a friend (unknown mods, malware, "Sign in to your account") did not appear: the window crashed before showing. Now they all open.

**1.42.0:**

- **Friends in the launcher:** find a friend by nick, see who is online and what they are playing, write to them in "Messages".
- **Game invites:** invite a friend to your world, and if they do not have the build, the launcher sends it; the world opens to LAN by itself, a friend can join even without a licence.
- **"Want to play" and "Ask to join",** notification cards with sound, the Account window redesigned for kids, into the game without a password after signing in to the account, and "Change password" without the old one.
- **Play time on every build,** a low disk space window, the crash helper recognises a full disk, empty mod configs and a mod not made for this Forge.

**Also in 1.41.8:** "What shall we add?" on the first install; import, mod sets, build settings and delete windows in the "Play with a friend" style; own build backgrounds; memory up to 32 GB; faster build list.

**Also in 1.41.7:** "Play with a friend" is clear for kids; the disconnect report names the real server; full texts in the password and game folder windows; [SECURITY.md](SECURITY.md) (Ukrainian).

**Also in 1.41.6:** Java installs even when an antivirus blocks the licence folder and moves to the backup folder by itself; a `/login` explanation when the server waited for a password; nicks without stray spaces or mixed alphabets.

**Also in 1.41.5:** the crash helper names a mod even when the crash report does not, "Mod A does not work with the mod B version" with a button for a stable or previous B, "Turn off" together with the mods that need it, Java goes to `%LOCALAPPDATA%\GummerCraft\runtime` when Windows guards Documents, "Play with a friend" for vanilla builds.

**Also in 1.41.4:** a mod installs from a beta when no release fits the build's loader (JEI for Fabric 1.20.1); clear errors on the Modrinth mods page; the Shaders tab says the build already has a shader mod.

**Also in 1.41.3:** Java installs even when an antivirus blocks Windows system files (`ucrtbase.dll`, `api-ms-win-*.dll` copies are skipped on Windows 10 and 11).

**Also in 1.41.2:**

- **Play with a friend in one click.** Right-click your build, "Play with a friend...", or the "Play with a friend!" sticker on the main page. Say whether your friend is nearby, and the launcher installs and sets up the right mod: on the same network or over the internet without port forwarding, even for a friend without a license, with voice chat as an option. Then short in-game steps, a "Send the build to a friend" button and, for LAN, a Windows Firewall check. Builds that already have such a mod are marked with a blue two-people badge.
- **Mod sets.** "Manage build", "Mods", "Mod sets": "Comfort", "Map", "Shaders" and "Ambience and sound". The launcher picks the mods for the build's loader and game version and installs everything in one click; "Remove set" removes only what the set added. A "Remove multiplayer mods" button is there too.
- **"Install a shader mod":** one button installs Iris and Sodium or Oculus and Embeddium when a build has no shader mod.
- **Mod version choice:** a "Version..." button next to "Install", and before launch the launcher can find versions of two incompatible mods that work together.
- **CurseForge as a backup source** for FPS mods, mod sets, "Play with a friend" and compatible versions, when Modrinth has nothing for the build.
- **Also:** the standard Windows file picker with thumbnails, a gear and a "Play with a friend" button on "Desktop" tiles, a "Play with a friend" checkbox in the account window before launch.

**Also in 1.41.1:**

- **Mods that fit the loader.** Mod updates, installs and the pre-launch auto-fix no longer install a mod version that needs a newer loader than the build has; the crash window updates the loader in one click.
- **The auto-fix no longer loops** and can be undone; "Has an update" in "My mods"; better crash help for the early Forge screen and blocked file writes.

The full list of changes is in the [CHANGELOG](CHANGELOG.md#english-changelog).

## Security and transparency

- What the launcher does on the network (every address and what is sent there), what it stores on the computer, and known limitations: [SECURITY.md](SECURITY.md).
- The launcher never turns off or bypasses your antivirus and never replaces Windows files. When an antivirus blocks part of Java, the launcher skips only Microsoft's copies of Windows libraries that Windows 10 and 11 never load from there, and licence texts, everything else stays required and hash-checked. The full explanation, and every program the launcher starts (including PowerShell, and why it uses `-EncodedCommand`), is in SECURITY.md: [Antivirus, Java and DLL](SECURITY.md#антивірус-java-і-dll) (Ukrainian).
- No ads. There are anonymous statistics: a random install ID (not derived from anything, no nickname or account), "game started" events with the pack name, "pack download" and a few others, each described in SECURITY.md. The word `off` in the `stats-id.txt` file in the launcher folder turns all of it off.
- Anyone can check the official build on our CDN: see [Verify the official build](#verify-the-official-build).
- SHA-256 of every release file is published in [Releases](https://github.com/gummerBurt/GummerCraftLauncher/releases). To check a downloaded file: `Get-FileHash GummerCraft.exe` in PowerShell or `sha256sum GummerCraft.exe` on Linux and macOS.

## Origin and license

This project is a fork of **SKCraft Launcher** (Albert Pham / sk89q and contributors) and is distributed under the same terms, the **GNU LGPL v3**, full text in [LICENSE.txt](LICENSE.txt); third-party contributions are also covered by the SKCraft BSD license, [licenses/BSD-contributors.txt](licenses/BSD-contributors.txt) (until 21.11.2026 it was at the end of LICENSE.txt). The original project's history is in the [SKCraft repository](https://github.com/SKCraft/Launcher).

Changes by the GummerCraft team (2021-2026): a new FlatLaf interface (`launcher-flat`, three looks), Ukrainian and English localisation, our own pack and Java runtime manifests, the Vanilla, Fabric, Quilt, Forge and NeoForge sections, Modrinth integration, build and mod management, the launch and crash helper, in-launcher support, import from other launchers, the Linux and Steam Deck installer. Full history in [CHANGELOG.md](CHANGELOG.md). Files added by the team live in the `com.gummer.*` packages and carry a `Copyright (C) GummerCraft` header; changed SKCraft files carry both copyrights.

## What the launcher does on your computer

- All files live **in one folder** `GummerCraft` in the folder Java treats as documents: `Documents\GummerCraft` on Windows, `~/GummerCraft` on Linux (the Linux and Steam Deck installer puts it there too). The path is stored in `GummerCraft/bootstrap.yml` and can be changed. Portable mode: a `portable.txt` file next to the launcher.
- Folder contents: `launcher/` (launcher jar), `runtime/` (portable Java, Eclipse Temurin builds), `assets/`, `libraries/`, `versions/` (Minecraft files), `instances/` (builds), `config.json` (settings), `accounts.dat` (saved accounts), since 1.32 `support.json` (support requests from the launcher), `launcher-ui.json` (tab, last build, "Straight to server"), `logs/launcher.log` (launcher log for the last three runs), `news-cache.json` and `vanilla_versions.json` (copies of the news and the Mojang version list), `stats-id.txt` (anonymous random install ID for counting players, contains nothing about you; `off` in the file turns it off, details in [SECURITY.md](SECURITY.md)). Vanilla versions go to `instances/vanilla-<version>`. Since 1.33 loader sections go to `instances/fabric-<version>`, `quilt-<version>`, `forge-<version>`, `neoforge-<version>` (the chosen loader version is in `fabric-loader.txt` and similar files in the pack folder), version lists are kept in `fabric_games.json`, `fabric_loaders.json`, `quilt_games.json`, `quilt_loaders.json`, `forge_versions.xml`, `forge_promotions.json`, `neoforge_versions.xml`, official Forge and NeoForge installers in `loaders/`. The GummerCraft account token and nickname (if the player signed in) are in `launcher-ui.json`, the password is stored nowhere. Since 1.32 `launcher/ui-scale.txt` may appear: a reduced interface scale if the launcher window does not fit the screen with Windows scaling (deleting the file breaks nothing).
- Since 1.32 new players get a single `GummerCraft.exe` with bundled Java (Eclipse Temurin JRE 17 on Windows 10+, JRE 8 on Windows 7/8.1). On first run it spends a few seconds unpacking the launcher and Java into `%LOCALAPPDATA%\GummerCraft\app` (no administrator rights), then opens the launcher. It creates no shortcuts, no "Programs and Features" entry and no registry changes; to remove it, delete that folder or, since 1.36.3, press "Delete the launcher and all builds" in the launcher settings. The point below is about the launcher itself.
- The launcher **does not write to the registry**, with one exception: the graphics card choice for a build (since 1.36.3; Build window, shown only on PCs with two graphics cards: "Let the system decide", "name (built-in)", "name (discrete)"). Since 1.36.11 the discrete card is the default: before every launch the launcher reads the list of graphics cards again and, if there are two (built-in and discrete), writes one value to `HKCU\Software\Microsoft\DirectX\UserGpuPreferences`: the name is the path to the Java the launcher installed, the data is `GpuPreference=1;` ("Power saving", built-in) or `GpuPreference=2;` ("High performance", discrete). This is exactly what the Windows "Graphics settings" page writes, and the value shows up there too. System Java and choices already made by the player in Windows are left alone; going back to "Let the system decide", deleting builds or ending up with one graphics card removes the value. Every step goes to the launcher log, and the list of written values is in `gpu-prefs.txt` in its folder. On Linux the discrete card only adds PRIME variables (`DRI_PRIME` or NVIDIA PRIME offload) to that one launch; macOS has no choice. Apart from that the launcher only reads the keys of installed Java to find it and, since 1.36, graphics card names (for the FPS preset recommendation and this choice; the names are not sent anywhere). It **does not add itself to autostart**, creates no services, scheduled tasks or shortcuts, and does not change files outside its folder.
- Since 1.36.3 the settings ("Advanced", "Deletion") have "Delete all builds" and "Delete the launcher and all builds". The second button removes its data folder, `%LOCALAPPDATA%\GummerCraft\app` and `bootstrap.yml` in Documents. Only what the launcher created is deleted, by a list of names: other files in the data folder stay.
- The only process it starts is the game itself.

Network connections, accounts and known limitations in detail: [SECURITY.md](SECURITY.md) (in Ukrainian).

## Building

You need **JDK 8** (building with another Java version stops with an error).

1. Copy `gradle.properties.example` to `gradle.properties` (the file is in `.gitignore`).
2. Set `microsoftClientId` in it: the ID of your own Azure app for Microsoft sign-in ([register an app](https://learn.microsoft.com/entra/identity-platform/quickstart-register-app), type "Personal Microsoft accounts", redirect `http://localhost`; Microsoft requires a separate approval for access to the Minecraft API). Without it the build stops with an error. The official GummerCraft ID is not part of the repository.
3. If `JAVA_HOME` does not point to JDK 8, set `org.gradle.java.home` in the same file.

```bash
./gradlew clean build
```

Or `build.bat` (Windows) / `build.sh` (Linux, macOS).

Output goes to `<module>/build/libs`. The bootstrapper exe wrapper (Launch4j):

```bash
./gradlew clean build createAllExecutables
```

The result is `launcher-bootstrap/build/launch4j/Gummer_Craft_launcher.exe`. Since 1.36.15 official releases are signed with a Certum code signing certificate (publisher "Open Source Developer, Mykola Netreba", key in Certum's SimplySign cloud, not in the repository); `tools/installer/sign.py` signs them. A build of your own is unsigned.

## Verify the official build

The official launcher on our CDN is built from this same code. Anyone can check it:

```bash
./gradlew clean build
python tools/verify-cdn.py
```

The script (Python 3 only, no third-party packages) takes the URL and SHA-256 of the current version from `cdn.gummer.cc/launcher/install/release.json`, downloads the official jar, checks the hash and compares its contents with your build file by file. Only `launcher.properties` should differ: the Microsoft app ID (not in the repository) and build data (`commit`, `branch`). The official jar contains the commit of this repository it was built from; if your build is from another commit, the script tells you which `git checkout` to do. The hash of the whole jar never matches, because zip stores file dates, so the contents are compared.

## Modules

| Module | Purpose |
|---|---|
| `launcher-bootstrap` | bootstrapper (exe/jar): finds the working folder, downloads and updates the launcher jar |
| `launcher` | core: accounts, pack installation, game launch |
| `launcher-flat` | GummerCraft interface (FlatLaf) |
| `launcher-shared` | code shared by the bootstrapper and the launcher |
| `launcher-builder` | tool that builds pack manifests for the CDN |
| `creator-tools` | graphical pack editor (from SKCraft) |
| `launcher-fancy` | old SKCraft interface, disabled in `settings.gradle` |

## Third-party code

Besides the dependencies Gradle pulls in (FlatLaf, Guava, Jackson and others, each under its own license), the repository contains files copied from other projects; their original copyright and license headers are kept in the files:

| Files | Source | License |
|---|---|---|
| `launcher/.../util/FlatClientProperties.java`, `FlatSystemProperties.java` | [FlatLaf](https://github.com/JFormDesigner/FlatLaf), FormDev Software GmbH | Apache 2.0 ([licenses/Apache-2.0.txt](licenses/Apache-2.0.txt)) |
| `launcher-flat/src/main/resources/com/gummer/launcher/fonts/Inter-*.ttf` | [Inter](https://github.com/rsms/inter) 4.0, The Inter Project Authors (from `flatlaf-fonts-inter`, converted from OTF to TrueType by `tools/inter-otf2ttf.py`, since 1.36.6) | SIL Open Font License 1.1 ([Inter-LICENSE.txt](launcher-flat/src/main/resources/com/gummer/launcher/fonts/Inter-LICENSE.txt)) |
| `launcher/.../popup/GraphicsUtilities.java`, `ShadowRenderer.java` | [SwingX](https://github.com/ebourg/swingx), Sun Microsystems / Romain Guy | LGPL 2.1+ (GraphicsUtilities also BSD) |
| `launcher-shared/.../tls/extra-roots.pem` | root certificates from Eclipse Temurin `cacerts` (Mozilla CA program) | public CA certificates |

## Developer notes

- Launcher translations: `launcher/src/main/resources/com/gummer/launcher/lang/Launcher_en_us.properties` and `Launcher_uk_ua.properties`; bootstrapper: `launcher-bootstrap/src/main/resources/com/skcraft/launcher/lang/Bootstrap.properties`.
- The main window in three looks: `launcher-flat/src/main/java/com/gummer/launcher/dialog/LauncherFrameFlat.java` (Liquid Glass), `LauncherFrameFlat2.java` (Classic), `LauncherFrameFlat3.java` (Library); pack background and logo: `FlatBackgroundPanel*.java`; colors and shapes of each look: `look/LookTheme.java`; the Build window: `dialog/InstanceManageDialog.java`. Icons and formats: `launcher/src/main/resources/com/skcraft/launcher`.
- Helper: pre-launch check in `launcher/.../manage/PreLaunchCheck.java`, crash analysis in `launcher/.../crash/CrashAnalyzer.java`; Modrinth in `launcher/.../manage/ModrinthBrowse.java` and the `modrinth` package.
- Window background: `launcher/src/main/resources/com/skcraft/launcher/ui/frame/bg.jpg` (1276x718). A pack's own background is `bg_<pack name>.jpg` next to it (name from the manifest, lowercase, e.g. `bg_staldayz.jpg`, 1276x718, drawn centered), its own logo is `logo_<pack name>.png` (PNG with transparency, fitted without stretching into the area of the standard 724x180 logo.png). They show when the pack is selected in the list (`FlatBackgroundPanel.showPack`). Background and logo offsets (in pixels) and custom button URLs: `frame_<pack name>.properties` next to them: `background.x/y`, `logo.x/y`, `wiki.url`, `telegram.url`, `discord.url`. Telegram/Discord button images with a channel name: `ui/button/telegram_<language>_<pack name>.png` (and `discord_...`).
- CDN, news and self-update URLs: `launcher/src/main/resources/com/skcraft/launcher/launcher.properties` and `launcher-bootstrap/src/main/resources/com/skcraft/launcher/bootstrap.properties`.
- The interface font is Inter (bundled, see "Third-party code"); an offline account nickname is 3-16 characters.
- Java runtime debugging: `launcher/src/main/java/com/skcraft/launcher/update/Updater.java`.
