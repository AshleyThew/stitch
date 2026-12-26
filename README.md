<div align="center">

<img src="docs/images/stitch.svg" width="88" alt="Stitch logo">

# Stitch

**Resource pack shaders that keep working under shader packs.**

Write a shader effect once. It runs in vanilla, and it keeps running when the player turns on Iris or OptiFine.

![Minecraft 1.18.2 to 26.4](https://img.shields.io/badge/Minecraft-1.18.2%20%E2%86%92%2026.4-62b47a)
![Fabric + Iris](https://img.shields.io/badge/Fabric-Iris-7c3aed)
![Forge + OptiFine](https://img.shields.io/badge/Forge-OptiFine-c0392b)
![GitHub Action](https://img.shields.io/badge/GitHub-Action-2088ff)
![Licence: PolyForm Noncommercial](https://img.shields.io/badge/licence-PolyForm%20Noncommercial-5c6b7a)

[Showcase](#the-showcase-pack) · [Quick start](#quick-start) · [Features](#features) · [Where it works](#where-it-works) · [Specification](docs/SPEC.md)

</div>

<br>

<img src="docs/images/hero.png" alt="Five armour sets under the Complementary shader pack at sunset: a starfield suit, lava-cracked basalt, glitching iron, gold plate with great feathered wings, and dissolving spectral mail">

<p align="center"><sub>Five armour sets from the <a href="examples/showcase/">showcase pack</a>, under the Complementary shader pack. Every effect is a resource pack stitch.</sub></p>

## Why

A resource pack can reshape how Minecraft draws things by shipping its own core shaders. Turn on a shader
pack and those shaders are thrown away: the shader pack draws the world with its own programs, and the
pack's effects vanish.

<img src="docs/images/compare.png" alt="The same scene three ways: vanilla with the effects; a shader pack without Stitch, the armour plain; a shader pack with Stitch, the effects back">

Stitch fixes that. A pack describes each effect as a **stitch**, a small GLSL function against a fixed
interface. Stitch weaves the same stitch into Minecraft's core shaders for every release when the pack
is built, and into the shader pack's programs when the game loads them. Armour, items in the world, and text
in the world (signs, and maps in item frames) can all carry stitches.

## The showcase pack

Five armour sets in [`examples/showcase`](examples/showcase/), one stitch each, drawn over five vanilla
materials. They need nothing but the pack in vanilla, and the Stitch mod under a shader pack.

<table>
  <tr>
    <td width="33%" align="center">
      <img src="docs/images/showcase/astral.gif" alt="Astral armour">
      <p><b>Astral</b> · diamond<br><sub>Each panel is a window onto a starfield fixed in the world. The pieces float free of the body.</sub></p>
    </td>
    <td width="33%" align="center">
      <img src="docs/images/showcase/magma.gif" alt="Magma armour">
      <p><b>Magma</b> · netherite<br><sub>Lava flows down the cracks in basalt plate, embers glow beside it, and the suit shimmers with heat.</sub></p>
    </td>
    <td width="33%" align="center">
      <img src="docs/images/showcase/glitch.gif" alt="Glitch armour">
      <p><b>Glitch</b> · iron<br><sub>Slices tear sideways, colours split, scanlines crawl and the circuits pulse.</sub></p>
    </td>
  </tr>
  <tr>
    <td width="33%" align="center">
      <img src="docs/images/showcase/seraph.gif" alt="Seraph armour">
      <p><b>Seraph</b> · gold<br><sub>Great feathered wings that beat. A chestplate has no wings; the stitch folds two of its own faces out into them.</sub></p>
    </td>
    <td width="33%" align="center">
      <img src="docs/images/showcase/phantom.gif" alt="Phantom armour">
      <p><b>Phantom</b> · chainmail<br><sub>Spectral mail that drifts, and burns away at glowing edges as it fades in and out. Its runes pulse.</sub></p>
    </td>
    <td width="33%" align="center">
      <img src="docs/images/showcase/player.gif" alt="A player wearing Seraph armour">
      <p><b>On a player</b><br><sub>Wings, shadows and all: the stitches follow the body's pose like any armour.</sub></p>
    </td>
  </tr>
</table>

The wings are the showpiece: no extra models and no mod for vanilla players. The vertex stitch takes the
chestplate's two side faces, moves each one's back edge behind the shoulder blades, and swings its front
edge out to a wing tip. The fragment stitch then draws the feathers.

## Quick start

**1. Write a stitch** under `assets/<namespace>/stitches/`: a JSON file and one or two GLSL functions.

```json
{
  "format": 1,
  "targets": ["armor"],
  "vertex": "example:stitches/glow.vert.glsl",
  "fragment": "example:stitches/glow.frag.glsl",
  "uniforms": ["game_time"],
  "requires": ["texture_size"]
}
```

```glsl
void stitch_vertex(inout StitchVertex v) {
    // move, recolour or hide the vertex
}

vec4 stitch_texel(StitchFragment f, vec4 texel) {
    // change the colour drawn
    return texel;
}
```

A target like `armor` covers everything of its kind, so a stitch checks it is looking at what it was
written for (usually a marker texel in its texture) and leaves everything else alone.

| Target | What it draws | Built into core shaders | Under shader packs |
|---|---|---|---|
| `armor` | worn armour | yes | yes |
| `item_world` | items in a hand, on the ground, in item frames, on armour stands | yes | yes |
| `text_world` | text in the world: signs, name tags, maps in item frames | yes | yes |
| `entity`, `glint` | entity models, enchantment glint | not yet (the build warns and leaves it out) | yes |

The [specification](docs/SPEC.md#targets) has every target and which programs each one reaches.

**2. Build it into the pack** with Stitch's GitHub Action:

```yaml
- uses: actions/checkout@v4
- uses: AshleyThew/stitch@v0
  with:
    pack: .
```

It fetches each Minecraft release's shaders from Mojang, weaves the stitches in, and writes them into the
pack as overlays, with their `pack.mcmeta` entries. A stitch that can't be woven fails the build. Where the
pack has its own core shader for a target, the stitches are woven into that one, so its own changes stay.

<details>
<summary><b>Action inputs, and a <code>pack.mcmeta</code> that loads everywhere</b></summary>

| Input | Default | Meaning |
|---|---|---|
| `pack` | `.` | The pack's folder (the one with `pack.mcmeta`) |
| `versions` | `1.18.2+` | Releases to build for: a range (`1.20.5-1.21.4`), from one on (`1.20.5+`), or a list |
| `output` | the pack | Where the overlays and `pack.mcmeta` are written |
| `base` | `true` | Also write the oldest range into the pack's base folder, for releases before overlays (to 1.20.1) |
| `strict` | `true` | Fail on warnings too, such as a stitch left out of a release that can't give what it needs |

Releases up to 1.20.1 load a pack only when its `pack_format` is exactly theirs. This `pack.mcmeta` is
accepted from 1.20.1 on:

```json
{
  "pack": {
    "description": "...",
    "pack_format": 15,
    "supported_formats": {"min_inclusive": 15, "max_inclusive": 255},
    "min_format": 15,
    "max_format": 255
  }
}
```

</details>

**3. Point shader pack players at the mod.** One jar for every game:
[`stitch.jar`](https://github.com/AshleyThew/stitch/releases/latest/download/stitch.jar), from the
[latest release](https://github.com/AshleyThew/stitch/releases/latest). It goes in the game's `mods`
folder, beside Iris or OptiFine:

| Loader | Shader mod | Minecraft |
|---|---|---|
| Fabric | Iris | 1.18.2 to 26.4 |
| Forge | OptiFine | 1.18.2 to 1.21.11, wherever OptiFine runs on Forge |

The mod needs nothing from the server, and does nothing without a shader pack.

<details>
<summary><b>For server authors: telling whether a player has the mod</b></summary>

The mod registers these plugin channels as it joins a server (a `minecraft:register` payload sent with
the client's brand), on Fabric from 0.6.6 and on Forge from 0.6.7, and never sends anything on them:

| Channel | Means |
|---|---|
| `stitch:installed` | Stitch is installed (0.6.6 or newer on Fabric, 0.6.7 or newer on Forge) |
| `stitch:format/<n>` | the stitch format it reads (`1`) |
| `stitch:version/<version>` | its version, lowercased (`0.6.6`) |

A Bukkit or Paper plugin reads them with the Bukkit API alone, no packet library:

```java
@EventHandler
public void onJoin(PlayerJoinEvent event) {
    Player player = event.getPlayer();
    // a second later: on 1.18.2 to 1.20.1 the channels arrive just after the join
    Bukkit.getScheduler().runTaskLater(plugin, () -> {
        boolean stitch = player.getListeningPluginChannels().contains("stitch:installed");
    }, 20L);
}
```

From 1.20.2 the channels are registered during configuration, before `PlayerJoinEvent`, and Paper fires no
`PlayerRegisterChannelEvent` for them: read `getListeningPluginChannels()` instead. On Forge 1.18.2 the
client also lists Forge's own channels beside these (`fml:handshake`, `forge:split` and others); on Forge 1.20.2
and 1.21.11 it lists only these. Checked in game on Forge 1.18.2 (with OptiFine), 1.20.2 and 1.21.11; the Forge
releases between rest on the same code.

</details>

## Features

| | |
|---|---|
| ✍️ **One definition** | A stitch is written once, against an interface that doesn't change with Minecraft's shaders or a shader pack's |
| 🧱 **Every release** | Compiled into vanilla core shader overlays for every release from 1.18.2 to 26.4, version differences handled for you |
| 🌄 **Under shader packs** | Woven into Iris's and OptiFine's programs as they load, shadow pass included, so shapes cast matching shadows |
| 🔺 **Shapes, not only colours** | Move or hide vertices: flared skirts, floating plates, wings made from a chestplate's own faces |
| 🗺️ **On the screen** | `screen_position` puts a vertex on the screen in front of the world, `view_rotation` gives the camera's turn and `final_color` draws a fragment unlit: a map in an item frame can be a minimap in the corner, under shader packs too |
| ⏱️ **Animation** | `game_time` in both functions, from Minecraft's clock (the shader pack's under OptiFine) |
| 🧩 **Packs side by side** | Each stitch's names are kept private, so stitches from different packs never collide |
| 🛡️ **Fails safe** | A stitch a program can't take is left out of that program alone, with a log line saying why; the shader pack still loads |

## Where it works

| Setup | Stitches apply |
|---|---|
| Vanilla, Sodium, or Iris and OptiFine with shaders off | yes, from the pack alone |
| Fabric with Iris and a shader pack | yes, with the mod |
| Forge with OptiFine and a shader pack | yes, with the mod, wherever OptiFine runs on Forge (1.18.2 to 1.21.11) |
| OptiFine without a mod loader | no: it can't load mods |

## Documentation

- [Specification](docs/SPEC.md): every field, target, function and capability of a stitch.
- [Showcase pack](examples/showcase/): the five armour sets above.
- [Flared leggings](examples/flared-leggings/): the smallest complete example, one vertex function.
- [Blockbench armour](examples/blockbench-armor/): a winged dragon knight built from Blockbench cubes and worn as armour (a
  prototype of model stitches, for 1.18.2 and 1.21.4).

<details>
<summary><b>Building from source</b></summary>

```
./gradlew :core:test
./gradlew :compiler:jar                                     the compiler the action runs
```

The mod is built in parts, one for each way a game names Minecraft's code, then merged into `stitch.jar`:

```
./gradlew :fabric:legacy:remapJar -Pstitch.fabric=1.18      Fabric 1.18.2
./gradlew :fabric:legacy:remapJar -Pstitch.fabric=1.19      Fabric 1.19 to 1.21.11
./gradlew :forge:legacy:reobfJar -Pstitch.forge=1.18        Forge 1.18.2
./gradlew :forge:legacy:reobfJar -Pstitch.forge=1.19        Forge 1.19 to 1.20.4
./gradlew :fabric:modern:jar -Pstitch.fabric=26.1 -Pstitch.minecraftJar=<26.1 client jar>
                                                            Fabric 26.1 and 26.2, Forge from 1.20.6
./gradlew :fabric:modern:jar -Pstitch.fabric=26.3 -Pstitch.minecraftJar=<26.3 client jar>
./gradlew :mod:jar                                          mod/build/libs/stitch.jar
```

Each part's resource pack reader is moved into a package of its own, and the loader's entry point picks
the running game's. Every class is Java 17's, since Forge 1.18.2 reads each class in a mod jar as it
starts; `:mod:jar` checks that.

Dependencies are pinned by checksum in `gradle/verification-metadata.xml`; a download that doesn't match
fails the build.

</details>

## Licence

[PolyForm Noncommercial 1.0.0](LICENSE.md): free for any noncommercial use.
