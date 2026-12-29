# GTNH QOL

[![Build](https://github.com/Slaurusse/GTNH-QOL/actions/workflows/build.yml/badge.svg?branch=main)](https://github.com/Slaurusse/GTNH-QOL/actions/workflows/build.yml?query=branch%3Amain)

**English** · [Русский](README.ru.md) &nbsp; | &nbsp; [Install](#installation) · [First plan](#your-first-plan) · [Storage](#find-items-and-fluids) · [Server setup](#optional-server-bridge) · [Build](#build-and-test)

GTNH QOL turns an NEI recipe into a checklist for **GregTech New Horizons 2.9.3** on Minecraft 1.7.10. Pick a target, see which materials you already have, and follow the next ingredient to a chest or a compatible machine. You can use the client on its own. An optional server bridge adds stock reports for ServerUtilities claims and team inventory tools.

> [!TIP]
> **When you reach EV and move storage and autocrafting to Applied Energistics 2 (AE2), we recommend turning QOL off.** Your ME network can take over most of the work. Save any plan you want to keep to Favorites first. Run `/gqol off` to clear the active plan and storage memory. Use `/gqol on` to enable QOL again.

> [!WARNING]
> This mod is still in development and has bugs. Check quantities and recipe choices before starting a large batch. See [Known issues](#known-issues).

![A production diagram for eight repeaters, with the crafting table and furnace branches converging on the final recipe](docs/screenshots/diagram-en.png)

*Eight repeaters in the Forge test client. The left panel groups materials by stage. Follow the colored arrows to see where each intermediate goes. All screenshots in this guide use sample data at 2× GUI scale.*

## Installation

**[Download the latest release](https://github.com/Slaurusse/GTNH-QOL/releases/latest)**. Under **Assets**, download the client JAR for your game. Only server admins need the separate bridge JAR. Each release links to the commits and changes since the previous version.

| Where | File | What it provides |
| --- | --- | --- |
| Client | `gtnhqol-0.3.14.jar` | NEI plans, crafting assistance, local storage search and navigation |
| Dedicated server, optional | `gtnhqol-bridge-0.3.7.jar` | Claim-wide stock reports and team features with ServerUtilities |

1. Close the game and put the client JAR in the instance's `mods` directory. Replace older versions of the same mod. If you have the source tree, [build the JARs](#build-and-test) first.
2. Join a world, run `/gqol` and turn on **Enable GTNH QOL**. The mod starts disabled.
3. In **Display → Language**, click **English** to switch to **Русский**. English is the default even when Minecraft uses another language. The choice is saved immediately. Item names, mod-provided recipe names and Minecraft's Controls screen follow the game language. Your saved plan and category names stay as written.
4. In **Keybinds**, assign **Import from NEI**, **Plan in inventory**, **Craft with NEI**, **Current plan diagram** and **Favorites**. Most actions start unbound. Press Delete or Backspace to clear a binding, or Esc to cancel.

The target pack supplies Forge 10.13.4.1614, NEI, GTNHLib, ModularUI2 and UniMixins. A client with QOL can join a server without the bridge. A server with the bridge can accept players without QOL. Bridges 0.3.5 and 0.3.6 remain compatible. The spawner filter needs at least 0.3.6. Searching backpacks requires bridge 0.3.7.

<details>
<summary>Display settings and language switch</summary>

![The Display tab with Language in the right column](docs/screenshots/settings-en.png)

</details>

## Your first plan

1. Open a recipe in NEI. You can also hover over the bracket or an item in an existing recipe group on the left, or use a recognized crafting grid. Click outside the NEI search field first.
2. Press **Import from NEI**. Open **Plan in inventory** to adjust the batch count, inspect the materials and choose a different production method. **Use existing stock** ends that branch at the selected component.
3. Read the HUD from the bottom up. The highlighted row is the current step. The counter shows how much you have and how much you need. Hold Shift to check the required inputs. The optional **Show “Insert” column** keeps input counts visible.
4. Pick up the missing materials. At a workbench, the hint at the top shows the available craft, missing ingredient or missing tool and the configured key. Press **Craft with NEI** once for a task or hold the binding to continue through available crafts. Release it to stop requesting more.
5. For a machine recipe, follow the route and load the indicated inputs yourself. QOL does not operate the machine or move resources out of storage.

NEI auto-crafting must be enabled. Keep the cursor empty and the search field unfocused. A 2×2 recipe can run in your inventory. Larger grids need a compatible crafting table. The Tinkers’ Construct crafting station also counts the attached chest exposed in its GUI. **Smart component list** folds routine crafting steps and keeps missing requirements visible.

### Controls while working

| Action | Default control |
| --- | --- |
| Free the cursor over the HUD | Tap Right Shift |
| Find an item / find its ingredients | Left / right click a task with the cursor free. A successful selection returns control to the game. |
| Move to the next / previous unfinished step | Ctrl + ↑ / Ctrl + ↓ |
| View input quantities | Hold Shift |
| Zoom around the pointer in the diagram | Mouse wheel |
| Pan the diagram | Drag the background, use arrow keys, or hold Shift / Ctrl while scrolling |
| Fit the plan on screen | 0 or **Fit** |
| Go back in the diagram | Right click |

Skipping a step leaves it unfinished. This lets you start a second batch while a machine runs. **Arrange** restores automatic layout. **Current step** and **Go to goal** focus the corresponding card. Drag cards, category headers or link labels to make space. The stage list totals components and shows the machines that use them.

### Reuse a recipe across plans

Save a component as a favorite and enable **×1** on its row. For example, save your preferred way to make sticks. With **Reuse favorite recipes** on, QOL can use it when another plan needs sticks. The planner scales the recipe to the missing amount and respects the output per batch. Updating the saved method updates automatic references. Explicit choices and the main target keep their own recipe.

- Left click a favorite to load it. Right click to edit, rename, move, replace or archive it.
- Create categories such as *Wires*, *Cables* or *LV*. Search the dropdown, drag rows to reorder them and use the category menu to rename or delete a category. Deleting a category moves its plans to **Uncategorized**.
- Categories affect presentation and sequencing. Automatic recipe lookup searches all categories. When possible, the plan uses freshly made intermediates before starting unrelated work.
- **Craft missing tools** cycles through steel, stainless steel, manasteel, vanadium steel, iron and off. A usable existing tool can be reused. Hiding tools changes the display. A missing required tool can still block a craft.

## Find items and fluids

Open **/gqol → Base resources**. This works even without a plan. Search by name, `@mod` or `#oreDictionaryName`. Sort by name or amount, and switch between a list and two grid sizes. Use **Set as default** to remember a view. The results and locations have independent scrollbars.

![Base resources with stock totals and the storage locations for a selected item](docs/screenshots/base-en.png)

- **All** shows known stock. **Plan** compares it with outstanding demand. **Fluids** reports liters, including supported tanks, hatches, multiblock storage and filled cells or buckets. One bucket is 1,000 L. Container items stay in the item list.
- Click a location or **Show nearest chest** to start a 30-second route. Enter targets the nearest matching result. A location in another dimension displays its coordinates.
- In an open chest, turquoise frames mark every matching stack, including the correct metadata and NBT. The player inventory and unrelated slots stay unchanged. Manual item search takes priority over plan outlines. With **Whole plan**, yellow frames also identify later steps when no manual search is active.
- **Storage → Blacklist** excludes a container from searches. **Storage → Machines** only excludes the selected machine from work routes. Choose **Select in world**, then left click the block to exclude it or right click to cancel. Click an excluded row to restore it.

<details>
<summary>Fluid storage and slot highlighting</summary>

![Water in tanks, hatches and buckets](docs/screenshots/fluids-en.png)

![Two matching stacks highlighted without dimming the chest](docs/screenshots/slots.png)

</details>

### Loot storage and machine inputs

Open **Base resources → Storage → Loot storage**. Click a row to toggle it, or use **Select in world** and left click the block. Right click cancels. The list is saved per server or single-player world and dimension. Mark only containers you use for this work. Adding a container to the blacklist removes its loot designation.

- A marked chest contributes its known contents to the plan, including reusable tools and finished items. Three ingots in your inventory and five in the chest count as eight. In compatibility mode, open the chest once or use a synchronized view. A FindIt location alone supplies no count.
- QOL highlights loot storage used by the current recipe. The automatic arrow stays on the workbench or machine. To navigate directly to that chest, select it in **Base resources** or search for the item from the HUD.
- A connected Tinkers’ Crafting Station uses its live side slots once. NEI can craft with those items. For a separate chest, **From loot storage** shows what to carry for the current recipe. The client cannot pull items remotely.
- When you load a matching furnace or GregTech machine yourself, **Loaded** shows the batches already supplied. The remaining input counts account for the first batch even if it immediately disappears into the machine. Only actual outputs count as finished. Use **Ctrl + ↑ / ↓** to work on another step while you wait. Inventory refreshes preserve the manual choice.
- **Awaiting output** means the machine has enough inputs. QOL shows the finished count and prompts you to collect when the batch finishes or a full stack is ready. Spare inputs reported in that machine stay available for other steps. Take them out before the machine uses them.
- Tracking is local to the active plan and relies on transfers the client can see in the open GUI. It cannot confirm machine progress or observe pipes. If you cancel a job, use `/gqol unload` to clear the input reservations without clearing the plan. Reservations expire after 30 minutes without a transfer.

### Routes and search modes

Automatic routes follow the current unfinished step. Set **Storage priority** to prefer the most stock or allow any source. **Machine priority** defaults to the highest compatible tier, then the nearest machine at that tier. **Nearest** puts distance first. Search checks the recipe map and voltage in loaded chunks within 128 blocks. It supports single-block GregTech machines, including suitable ULV and bronze or steel steam machines. Steam search can be disabled. Workbench and machine routes have separate switches. The arrow shows direction and does not plan a walkable path around walls.

| Mode | How counts are obtained |
| --- | --- |
| Compatibility | FindIt can locate nearby items where available. Positions alone never count as stock. Open containers, supported hologram data and compatible storage displays supply quantities. Closed storage can be stale or unknown. |
| Full | The bridge reads supported storage in loaded team claims across dimensions. It reports coverage and can flag partial results. The client falls back to compatibility if the bridge becomes unavailable. |

**Search mode → Auto** negotiates the bridge when connected. Choose **Compatibility** to stay local. **Base refresh → Auto** requests a report roughly every five seconds when busy and every ten seconds in the background. Fixed intervals are available. **Refresh** requests an update immediately.

## Optional server bridge

Install only the bridge JAR in the dedicated server's `mods` directory while the server is stopped. Use the pack's ServerUtilities, ModularUI2 and UniMixins. For full mode the client needs storage memory, storage search and automatic detection enabled.

**Server owners should review team inventory access before enabling the bridge.** The team editor is enabled by default. Members can move real items in and out of a teammate's online or offline inventory, including supported equipment and ender chest slots. Set `inventory.teamEditor=false` in `config/gtnhqol-bridge.cfg` to disable editing. Restart after configuration changes. Back up the world before using the editor.

- **Team** lists online and offline teammates. Click a name or use `/afinv <player>`. The viewer needs QOL in full mode. The server verifies membership and limits each target to one editor. Changes are saved. Avoid another mod registering the same command.
- **Base resources → Teammates** searches online teammates’ main inventories for missing plan items. Bridge 0.3.7 also checks worn and carried Adventure Backpack and Backpack items, plus Forestry backpacks. Item names follow the viewer’s Minecraft language and resource packs. The QOL language controls the “In backpacks” label. The number in brackets is included in the total. For example, 3 ingots in a hotbar and 5 in a pack give a total of 8. The search reads one level of storage. Set `inventory.teamBackpacks=false` in the bridge config to limit searches to the main inventory. Only the requester sees the results in chat. The search checks up to 512 types and reports up to 40 matches. It does not reserve items.
- **Storage filtering** uses the server's `storage.blacklist` list, one rule per line. Examples include `0:123:64:-8` for one block, `minecraft:chest` for a block type and `gregtech:gt.blockmachines@123` for a machine variant. Fully qualified block or machine class names also work.

The scanner does not force-load chunks. Unsupported inventories, ME networks and personal ender chests are excluded from stock reports. Bridge 0.3.6 and later skip generated chests. For chests of unknown origin it checks saved structure boundaries and looks for a loaded mob spawner within 6 blocks, including height and across chunk borders. A recorded player placement takes priority, so a chest you place next to a mob farm stays in the report.

## Known issues

- Compatibility mode can see only loaded spawners and cannot verify who placed a chest. The same 6-block filter can therefore hide your own chest near a farm. Old dungeon chests with no recorded structure or visible spawner may still appear. Add them to the blacklist.
- Cached quantities can lag behind other players' changes. Refresh the report or reopen the container in compatibility mode.
- Automatic recipe selection can pick a route that needs a machine or fluid you lack. Check the diagram and choose a different recipe or save a preferred component in Favorites.

To report a bug, [open an issue](https://github.com/Slaurusse/GTNH-QOL/issues) with your client and bridge versions, search mode, steps to reproduce and a screenshot if relevant.

## Commands and saved data

| Command | Effect |
| --- | --- |
| `/gqol` | Reopen the last menu section |
| `/gqol on` / `/gqol off` | Enable or disable the mod. Disabling clears the active copy for this world. |
| `/gqol hide` / `/gqol show` | Hide or restore hints while keeping the plan |
| `/gqol route` | Diagnose the workbench or machine route |
| `/gqol clear` | Clear the active plan and its saved copy. Favorites stay intact. |

Settings live in `config/gtnhqol.cfg`. Active plans are saved per player and world or server in `config/gtnhqol-active/`. Favorites, ordering and categories are in `config/gtnhqol-favorites/`. **Reset plan and storage memory** also clears local storage observations. It leaves favorites and physical inventories alone. Archived plans use the `.bak` suffix. Replaced recipes keep a `.previous` copy.

## Build and test

For development builds, sign in to GitHub, open a successful [Actions run](https://github.com/Slaurusse/GTNH-QOL/actions/workflows/build.yml?query=branch%3Amain) and scroll to **Artifacts**.

GitHub Actions runs the unit tests on pushes and pull requests. You can also start a build from **Actions → Build → Run workflow**. The `verifyModJars` task runs `reobfJar`, checks each JAR's entry point, version, license and language files, and stages the installable files under `build/verified/`. The graphical Forge checks below run separately.

The project uses the included Gradle wrapper, JDK 25 for the build and Java 8 bytecode for the mod. Dependencies are pinned in [dependencies.gradle](dependencies.gradle).

```powershell
.\gradlew.bat test verifyModJars
```

On Linux or macOS run `./gradlew test verifyModJars`. Both installable JARs also appear under `build/libs/`. Avoid installing the `-dev` JAR.

Run `./gradlew -PqolSmoke runClient` for the isolated Forge checks. Optional `-PqolFindItJar=<path>` and `-PqolGregTechJar=<path>` enable extra checks with local mod JARs. The client renders sample plans and chests and saves screenshots under `run/client/screenshots/`. Check the log for `QOL_MUI_PASSED` and absence of `QOL_SMOKE_FAILED`. These checks do not connect to a live server.

### Publishing a release

Push a tag named `vX.Y.Z` that matches `modVersion` in `gradle.properties`. After the tests pass, Actions publishes the two verified JARs to [Releases](https://github.com/Slaurusse/GTNH-QOL/releases). The bridge keeps its own version. Release notes list commits since the highest earlier stable release in the tag's history and include a comparison link. The first release lists the entire history.

## License

GTNH QOL is licensed under the [GNU General Public License, version 3 only](LICENSE) (`GPL-3.0-only`).
