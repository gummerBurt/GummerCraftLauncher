# e4all 2.6.1-gc1

The author removed e4all from Modrinth and CurseForge in December 2026. e4mc covers most game versions, but not Forge 1.20.6+ and not Minecraft 26.4+. For these the launcher installs this build ("Play with a friend", over the internet).

- Original: https://github.com/Synquox/e4all, MIT, © 2026 Synquox (`LICENSE`), commit `5ad565dfb3c78abbefae828ee6acca21b92755b7` (2.6.1-beta).
- Changes: `e4all-2.6.1-gc1.patch`.
  - Forge 26.4+: `ClientboundHelloPacket` and `net.minecraft.util.Crypt` no longer exist there, and Forge refuses a mixin that mentions a missing class. These mixins are applied only where the classes exist.
  - Forge 1.20.6: `IdDispatchCodecMixin` (only logs) has a wrong signature there and is skipped.
  - `maven.is-quite.gay` is no longer asked for Fabric, Forge and Architectury artifacts.
  - The description says that this is an unofficial build, and the license is inside the jar.
- Build (JDK 21): `git apply e4all-2.6.1-gc1.patch`, then `./gradlew :forge-modern:assemble :neoforge:assemble :fabric:assemble`.
- Files and hashes: section `own` in `launcher/src/main/resources/com/gummer/launcher/manage/mod-sets.json`.

The mod sends the game through the relays of e4mc, and downloads its native library from `github.com/Synquox/e4all-natives` with a pinned SHA-256.
