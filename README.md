# Gold client 0.7.0 (Meteor addon, Minecraft 26.2, Fabric)
Upload everything in this folder to your GitHub repo (replace the old files, and delete the files that no longer
exist: SusChunksFinder, SusCategory, GoldSky, SusCommand), wait for the build in the Actions tab, download
gold-client-jar -> gold-client-0.7.0.jar into .minecraft/mods.

In game: Meteor GUI (Shift) -> Gold category:
 Deep Scan, Amethyst ESP, Dig ESP, Better Name Protect, Better Freelook, Better Freecam, Custom Sky, Block Outline,
 Gold GUI, Hand Glow.
Chat command: .deepscan list / clear / export
HUD editor: add "gold-addon-text" (the blocky GOLD CLiENT logo with a gold glint) and drag it where you want it.

## What changed in 0.7.0
- Dig ESP (new): finds places where a player dug into the ground, using things terrain generation does not make:
  straight walled-in tunnels (1x1 up to 5x5, set max width / height), straight vertical shafts, and buried "foreign"
  blocks (cobblestone, planks, torches, chests, glass... anything that is not a natural underground block). Also flags
  stone in the deepslate layer (below y -9) and deepslate in the stone layer (above y 1). Chunks that look like a
  mineshaft, stronghold, dungeon or ancient city are skipped. Foreign blocks are Overworld only; tunnels and shafts
  also work in the Nether. Add anything that gives false alarms to "ignored-blocks". Chat alert once per dig site.
- Better Name Protect (new): replaces the username of EVERY player (name tags, tab list, chat, death messages,
  scoreboard) so videos do not leak names. Styles: Template ("Player {n}", the number stays fixed per player),
  Stars, Scramble. "custom-names" takes RealName=Alias lines. Optional "protect-self". This is the first mixin in the
  addon (StringDecomposerMixin + gold-client.mixins.json). If the hook ever stops working after a Minecraft update the
  module tells you in chat after 10 seconds. Text drawn by Meteor's own Nametags module is not covered.

## What changed in 0.6.0
- Hand Glow (new): customisable glow around your first-person hand and the items in your main hand and off hand.
  White by default; Static / Rainbow / Gradient / Pulse colours, glow width, intensity, item / empty-hand size,
  separate off-hand colour, breathe + fade animation, and X / Y offset sliders per hand to line the glow up with your
  hand (it depends on your FOV / Hand View). It is drawn as a feathered ring in screen space, not a pixel-exact outline.
- "Gold Client" text (changed): now the blocky yellow GOLD CLiENT logo from the reference picture (drawn with
  rectangles, so no font is needed) with a gold glint + sparkle sweeping over it. Used by the HUD element
  (settings: scale, glint, glow, pop-in) and the Gold GUI title (new "title-raise" setting lifts it off the bottom edge;
  the old "title-text" setting is gone because the logo is fixed).

## What changed in 0.5.0
- Custom Sky (new): animated stars (twinkle + rotation), galaxy band, drifting nebula/clouds, aurora curtains and
  shooting stars. Themes: Gold, Galaxy, Normal Sky, Night Sky, Custom. Picking a theme loads a preset into every
  setting; every colour, amount, size and speed stays editable. Also colours the sky background through Meteor's
  Ambience module (if present).
- Block Outline (new): custom outline for the block you look at - full wireframe / corner brackets / fill, glow,
  thickness, Static / Rainbow / Gradient / Pulse colours, grow-in and breathe animation, spinning rings on the
  targeted face.

## What changed in 0.4.0
- Amethyst ESP (new): boxes every fully grown amethyst cluster and the geode around them.
- Deep Scan (rewritten): base-only detection. A chunk is flagged by one strong sign (beacon, hopper, shulker,
  ender chest, signs...) or by several different weak signs (many chests, spawner, rotated deepslate, building
  blocks...). Natural structures (mineshaft, stronghold, village, ancient city, fortress) are filtered out.
- Sus Chunks Finder, Gold Sky and the .sus command: removed.
- Better Freecam: blocks your real player cannot reach are never broken while in freecam.
- Gold GUI (rewritten): rounded dark-gold panels, centered module names, shimmering "Gold Client" at the bottom,
  pop in / pop out animation.
