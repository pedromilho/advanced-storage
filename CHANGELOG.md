# Changelog

## 1.1.4

- Fixed a disconnect when opening storage interfaces with items that have custom quality levels.
- Fixed incorrect rarity colors for those items.

## 1.1.3

- Updated to Hytale 0.8.3.

## 1.1.2

- Updated to Hytale 0.8.2.
- Changed the author credit to mil.

## 1.1.1

- Updated to Hytale 0.8.0 and adapted conduit connections to the new chunk grid API.

## 1.1.0

- Runic Conduits, Archive Item Gates, and Arcane Item Exporters can move items without a storage network.
- Gates and Exporters can supply compatible processing benches such as Furnaces and collect their finished outputs.
- Conduits and Gates share a direction settings screen with a whitelist, a blacklist, and Shift-click filter editing.
- Conduits support chests placed on top and can connect from below. Only conduits next to a compatible inventory show an interaction prompt.
- The Traveler's Catalog works from the off-hand.
- Added Deposit All to the Catalog. It leaves the hotbar and Storage Seals in place.
- Crafting and bench upgrades are free in Creative mode.

## 1.0.7

- Tooltips now show EMC per item and per stack when Advanced Equivalency is installed.

## 1.0.6

- Added workbench-style recipe tabs and grouped recipes by availability and required tier.
- Added missing ingredient indicators, bench upgrade costs, and upgrade progress.
- Crafting can use ingredients from the player inventory and the network. Craft x10 completes instantly, and crafted items fill existing stacks first.
- Improved scrolling in Network Storage, recipe grids, and recipe tabs.
- Updated Catalog tooltips, fixed raw tags in item descriptions, and added optional Advanced Equivalency EMC support.
- Fixed double-click stacking pulling items from Network Storage.

## 1.0.5

- Fixed duplicate Shift-click withdrawals in single-player.
- Shift-click now installs compatible workbenches in free Catalog slots in single-player and on dedicated servers.
- Limited tooltip descriptions to three lines.

## 1.0.4

- Fixed a Runic Catalog crash when displaying recipes from Ore Crusher and other mods that add item metadata.

## 1.0.3

- Added Shift-drag to deposit or withdraw multiple stacks in the Catalog. A deposit can span the inventory and hotbar, and Windows single-player supports starting between slots.
- Fixed Shift-click withdrawals for entries larger than one stack.
- Added available/required ingredient counts to recipes.

## 1.0.2

- Updated to Hytale 0.7.7

## 1.0.1

- Updated compatibility to Hytale 0.7.6.

## 1.0.0

- Added remote storage access with the Archive Transmitter and Traveler's Catalog.
- Added network crafting, bench upgrades, and salvaging in the Runic Catalog.
- Added the Archive Item Gate and named Arcane Item Exporters with channel filters.
- Runic Conduits bridge compatible inventories and can collect finished Furnace output.
- Increased the Seal Archive to five slots and refreshed the Catalog interface and item tooltips.
- Added four recipes and made the Any Cobble ingredient accept natural stone.
- Targets Hytale 0.7.5.

## 0.1.0-beta

Primeira versão beta pública.

- Rede de armazenamento com Arcane Core, Seal Archive, Runic Conduit e Runic Catalog.
- Conexões automáticas dos conduits nas seis direções.
- Quatro slots por Archive e cinco tiers de seals, de 1.000 a 128.000 itens.
- Armazenamento persistente nos seals, pesquisa e ordenação automática no Catalog.
- Transferências por clique, arraste, Shift e divisão de pilhas.
- Onze receitas na Arcane Workbench, incluindo Blank Seal e Runic Book.
- Comando `/advancedstorage <item>` para receber os ingredientes de uma receita.
- Tooltips próprios nas interfaces do mod com aparência baseada no Hytale.
- Distribuição em um único JAR com código e assets.
