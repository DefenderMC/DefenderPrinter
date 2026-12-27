# DefenderPrinter 🖨️

**A printer for survival Minecraft. Put in paper and ink, pick a picture, and hang it on your wall. No mods for players.**

![The printer, empty and with a page in the tray](docs/printer.png)

<sub>Pictures are drawn from the plugin's own models, not taken in the game.</sub>

**New here?** [Install it](#install), then follow [the guide](#the-guide). It explains every item and every button.

## What it can do

- **Prints your own pictures**, from 1x1 to 5x5 blocks
- **Hang them with one click**: no item frames, and a gold line shows where the picture will be
- **Needs paper and ink**: a cartridge is good for 10 prints
- **A real screen**: pick the picture and the size, and see how much paper and ink is left
- **Add a picture in the game**: the button ADD LINK takes a link from Discord, Imgur, ImgBB, Tenor or Giphy

## Install

1. Install [ImageFrame](https://modrinth.com/plugin/imageframe). The plugin does not start without it.
2. Download the jar from [Releases](https://github.com/DefenderMC/DefenderPrinter/releases) and put it into the `plugins` folder of your Paper server.
3. Set [DefenderPack](https://github.com/DefenderMC/DefenderPack) as the server's resource pack. [Here is how](https://github.com/DefenderMC/DefenderPack#how-to-install-it). Without it the items and screens look broken.
4. Restart.

Optional: **PacketEvents**. It hides the player's own items while a screen is open.

## The guide

1. [Make the printer and the ink](#1-make-the-printer-and-the-ink)
2. [Fill it](#2-fill-it)
3. [Add your picture](#3-add-your-picture)
4. [Print it](#4-print-it)
5. [The buttons](#5-the-buttons)
6. [It does not work?](#it-does-not-work)

### 1. Make the printer and the ink

<img src="docs/recipes/printer.png" width="400" alt="Printer: iron ingot, glass, iron ingot, redstone, dispenser, redstone, 3 iron ingots"> <img src="docs/recipes/ink.png" width="400" alt="Ink Cartridge: iron nugget, cyan dye, iron nugget, magenta dye, ink sac, yellow dye, 3 iron nuggets">

You also need normal **paper**. Place the printer like a block and right-click it.

### 2. Fill it

1. Take paper and an ink cartridge with you.
2. Press **+ PAPER**. It takes the paper out of your inventory, up to 64.
3. Press **+ INK**. One cartridge is good for 10 prints. A new one only fits when the old one is empty.

### 3. Add your picture

1. Get a link that ends at the picture itself. It works with **Discord, Imgur, ImgBB, Tenor and Giphy**. For example, right-click a picture in Discord and pick "Copy Link".
2. Press **ADD LINK**.
3. Type a name, paste the link and press **Add**.

You can have 10 pictures.

### 4. Print it

1. Pick your picture with the arrows.
2. Pick the size, from 1:1 to 5:5. That is how many blocks wide and high it gets.
3. Press **PRINT** and wait a few seconds.
4. When it is ready, press **COLLECT**. You need a free place in your inventory.
5. **Right-click a wall with the picture.** A floor or a ceiling works too. The middle goes where you look. A gold line means that it fits, a red one means that there is no room.

To take it down, punch it. You get it back. Only the player who hung it and admins can do that.

| Size | Paper | Ink | Time |
|---|---|---|---|
| 1:1 | 1 | 1 | 5 seconds |
| 2:2 | 4 | 1 | 7 seconds |
| 3:3 | 9 | 1 | 9 seconds |
| 4:4 | 16 | 1 | 11 seconds |
| 5:5 | 25 | 1 | 13 seconds |

### 5. The buttons

![The printer screen before and while printing](docs/screen.png)

| Button | What it does |
|---|---|
| Arrows | The next picture |
| 1:1 to 5:5 | The size |
| ADD LINK | A new picture |
| PRINT | Starts printing |
| DELETE | Click it twice, and the picture is gone |
| + PAPER and + INK | Fill the printer |
| The big one at the bottom | COLLECT, when your page is ready |

### It does not work?

| Problem | Answer |
|---|---|
| "Empty the tray" | There is a finished page in the printer. Its owner has to collect it first |
| "Not your page" | Only the player who printed it can collect it |
| "Use a picture link from ..." | The link is from another site. Upload the picture to one of the five and copy that link |
| "No wall behind a part" | Every part of the picture needs a solid block behind it |
| "Something is in the way" | The blocks in front of the wall have to be free |
| "Sneak and right-click to hang it on this block" | You clicked a chest, a door or something like that. Hold Shift |
| I have maps from an older version | They still work in item frames, and the wood of the frame is hidden |
| I want to move the printer | Break it. You get the paper back, and it keeps its ink |

## Commands

| Command | What it does | Permission |
|---|---|---|
| `/printer [player]` | Gives a printer | `defender.printer` |
| `/printer ink <player>` | Gives ink | `defender.printer` |
| `/printer add <player> <name> <link>` | Adds a picture for a player | `defender.printer` |
| `/printer list <player>` | The pictures of a player | `defender.printer` |
| `/printer remove <player> <name>` | Removes a picture | `defender.printer` |
| `/recipes` | The recipes of all Defender plugins | everyone |

OPs have the permission.

## Build it yourself

You need Java 21 or newer and Maven.

```
mvn package
```

The jar is then `target/DefenderPrinter-2.3.0.jar`.

## Good to know

- A player can have 10 pictures. A picture can have 10 MB and 25 million pixels, as PNG, JPG or GIF.
- Players choose the pictures themselves, so look at what they print.
- The inner names `stalin:` and `stalinradio` are from the first version. Items that players already own depend on them, so they stay.
- If the server used the plugin under its old name, StalinPrinter, its folder is copied over at the first start.

## About

Made by Defender_XD1 for our own SMP, with a lot of help from AI. Tested on Paper 26.3.

## Licence

[GPL-3.0](LICENSE). It uses the API of ImageFrame and PacketEvents, both GPL-3.0.
