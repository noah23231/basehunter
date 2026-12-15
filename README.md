# BaseHunter (Fabric, Minecraft 26.3, client-side)

Build (needs JDK 25 and internet access to maven.fabricmc.net / libraries.minecraft.net):

    ./gradlew build          # Windows: gradlew.bat build

Jar: build/libs/basehunter-1.0.0.jar  ->  put it in .minecraft/mods together with Fabric API 0.169.x+26.3.
Fabric Loader >= 0.20.1, Java 25. Right Shift opens the GUI (rebindable in Controls).

## Status: NEVER COMPILED AGAINST MINECRAFT
Written without access to the Minecraft jar. Build files come from fabric-example-mod branch 26.3. Fabric API calls were checked against
the Fabric API 26.3 source. Vanilla calls were not. Expect a handful of compile errors; they point at the lines below.

Unverified (first suspects if the build fails or nothing draws):
- util/Draw.java: Gizmos.cuboid / Gizmos.line / GizmoStyle.fill / strokeAndFill / .setAlwaysOnTop(), and whether the gizmo collector is active during BEFORE_GIZMOS.
  If boxes do not appear: GUI > Settings > Render backend = Geometry (built only from calls in Fabric's own 26.3 tests; boxes only, no tracers/text/rings).
- util/Inv.java: Inventory.getSelectedSlot/setSelectedSlot, EnchantmentHelper.getItemEnchantmentLevel, registryAccess().lookupOrThrow(...).getOrThrow(key)
- Targets/Mace/Spear: Level.entitiesForRendering, MultiPlayerGameMode.attack, Player.getAttackStrengthScale, LivingEntity.getArmorValue, Entity.fallDistance
- BaseFinder/ChunkScanModule/TunnelFinder: LevelChunk.getSections/getMinSectionY, LevelChunkSection.maybeHas/getBlockState, Level.hasChunk, getMinY/getMaxY
- BaseFinder.export: ServerData.ip

Spear numbers (ranges, hold ticks, pause) are tunables, not values read from the game.
Mace Assist uses the normal attack path only (no fall-distance / packet spoofing).

Not included: X-Ray, Freecam, New Chunks, Old Chunks (see chat).

Files: config/basehunter.properties (settings), basehunter-friends.txt, basehunter-blocks.txt (Block ESP custom list), basehunter-ignored.txt.

## No JDK? Build on GitHub
Create a new GitHub repo, upload everything in this folder (including the hidden .github folder), open the Actions tab, run "build",
then download the "basehunter-jar" artifact. Use basehunter-1.0.0.jar (not the -sources one).
