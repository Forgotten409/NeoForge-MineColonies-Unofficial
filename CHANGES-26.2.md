# MineColonies Unofficial Port: Minecraft 26.2 changes

Port of Forgotten409/Time_God's NeoForge MineColonies unofficial port to
**Minecraft 26.2 / NeoForge 26.2.0.93**. Built with `gradlew publishJar`, tested on a client
(Windows) in 26.2 only. The 26.1.2 build was not tested by me.

Most of this was done with the help of an AI assistant (Claude). GPL-3.0 and all credits
(Forgotten409 / Time_God, LDT Team) are kept.

## General
- Adapted the code to the 26.2 / NeoForge 26.2.0.93 APIs.
- `build.gradle`: `src/main/resources-publish` is also a resource directory, so it ends up in the published jar.

## Rendering (26.2 submit-node pipeline)
- `structurize/client/BlueprintRenderer.java`: building ghost preview drawn through `SubmitCustomGeometryEvent`
  (real block colours, Domum Ornamentum model data, biome tints, no placeholder blocks, disappears after placement).
- `structurize/util/WorldRenderMacros.java`: line boxes, filled boxes and floating text are recorded during the
  level stage events and submitted one frame later through `submitCustomGeometry` / `submitText`.
- `structurize/event/ClientEventSubscriber.java`: `SubmitCustomGeometryEvent` handler that submits the recorded draws.
- `minecolonies/.../ColonyBorderRenderer.java`: colony borders and build-limit boxes (ghost and placed buildings).
- `PathfindingDebugRenderer.java`, `TileEntityColonySignRenderer.java`: debug overlay (boxes, lines, floating text)
  and sign labels re-enabled. **Not tested in game.**

## Textures and assets
- `portassets/PortAssetConverter.java`: block models can only use sprites from the blocks atlas in 26.2, so item
  sprites used by hut models (arrow, egg, feather, shears...) are rewritten to renamed block sprites
  (`minecolonies:block/port_item_<name>`), recursively over the whole model tree.
- `assets/minecraft/atlases/blocks.json`: the matching sprite renames.
- `blockui/views/BOWindow.java`: render scale is capped at 1 for the oversized window render types (fixes double
  scaling when GUI Scale is not 1).

## Bug fixes
- `placementhandlers/JigsawPlacementHandler.java`: null guard in `getRequiredItems` (a builder AI error appeared when a
  blueprint tile entity was missing). Root cause not found: some Shire blueprints log
  "Skipping tile entity ... outside structure bounds". With the guard the block is treated as needing no items.

## JourneyMap (API 26.2-2.0.0)
- `compatibility/journeymap/*`: `Context` moved from `client.display` to `common`, options moved from `client.option`
  to `common.option`; the waypoint icon setter is looked up by name because it was renamed. Works in game.

## New: builder resources HUD
- `core/client/hud/BuilderResourceHud.java`, `BuilderResourceHudScreen.java`, `assets/minecolonies_hud/lang/*`.
- On-screen list of what each builder still needs, shown while a linked Resource Scroll is in the inventory.
  One panel per builder, item icon and name, how many the player is missing (e.g. `-111`), delivered/needed,
  same colours as the scroll window, fully carried items at the bottom.
- Drawn above inventory/crafting screens (`ScreenEvent.Render.Post`), with item tooltips on hover.
- Position and size are adjustable in game (key K, saved in `config/minecolonies_resource_hud.properties`).
- `MineColonies.java`: registers the HUD on the client.

## Known limits
- Debug overlay and floating debug text: re-enabled but not tested.
- No integrity check (hashes) on the downloaded source jars.
