# Advanced Storage

Create magical storage networks, access your items from a single interface, and keep your resources organized without the need of chests. Advanced Storage is a Refined Storage-inspired mod, themed to fit Hytale's fantasy setting.

## Installation

Use Advanced Storage **1.1.0** with Hytale **0.7.7**. Place `advanced-storage-1.1.0.jar` in `UserData/Mods` and enable **AdvancedStorage** in your world. Replace the previous JAR when upgrading. Published builds are listed on the [releases page](https://github.com/pedromilho/advanced-storage/releases).

## Setting up the network

Connect **Seal Archive → Runic Conduit → Arcane Core → Runic Conduit → Runic Catalog**.

- **Arcane Core:** activates the network and displays its connected blocks.
- **Seal Archive:** holds five Storage Seals in horizontal slots.
- **Runic Conduit:** automatically connects blocks in all six directions, including underneath a Core, Catalog, or Transmitter. To move items between inventories without a network, open the conduit by the source and check **Receive** on the side facing it. Open the conduit by the destination and check **Send** on the side facing that inventory. Directions are relative to where you open the conduit. In **White List** or **Black List**, drag or Shift-click items from your inventory to add them. Right-click or Shift-click a filter to clear it.
- **Runic Catalog:** lets you search, sort, deposit, and withdraw items.
- **Archive Transmitter:** connects Traveler's Catalogs to its network through its tablet list.
- **Traveler's Catalog:** opens the same storage interface remotely in the same world. Right-click with it in your main hand or active off-hand slot.
- **Archive Item Gate:** moves items between inventories, with or without a storage network. Use **Directions**, **White List**, and **Black List** to configure it the same way as a Runic Conduit. It can also feed compatible processing benches and collect their finished outputs.
- **Arcane Item Exporter:** sends items between paired Exporters on the same channel, including between two inventories without an Arcane Core. Name each Exporter to identify it in the channel list.
- **Blank Seal** and **Runic Book:** crafting components.

Storage Seals retain their contents when removed from an Archive. They cannot be stored inside the network.

For remote access, connect an Archive Transmitter to the network, open it, and select **Connect** beside your tablet. **Disconnect** revokes the tablet's access. The link belongs to the tablet and survives death and server restarts. The storage network requires an Arcane Core.

| Seal | Capacity in individual items |
| --- | ---: |
| Tier 1 | 1,000 |
| Tier 2 | 4,000 |
| Tier 3 | 16,000 |
| Tier 4 | 64,000 |
| Tier 5 | 128,000 |

## Network crafting

Install crafting tables in the ten slots below the player inventory in a Runic Catalog. Select a table using its icon and name in the left sidebar. Recipes replace the network item grid while the player inventory stays in place; **Network storage** switches back.

Crafting uses ingredients from the connected seals and the player inventory and delivers finished items to the player inventory. In Creative, crafting and bench upgrades cost no ingredients. The Salvager's Workbench returns its outputs directly to the network. Installed table upgrades remain on their items when removed and reinstalled. Traveler's Catalog can use the crafting tables installed on the same network.

**Deposit All** moves items from the player inventory and backpack into the network, leaving the hotbar and storage seals in place.

## Crafting

All fifteen mod recipes are available at the **Arcane Workbench → Misc**.

## License

The original Advanced Storage code and assets are proprietary. Official releases may be installed and played in Hytale. See [LICENSE](LICENSE) for the terms.

The Catalog UI now uses the internal [UI component library](docs/ui-library.md). Network and recipe lists use the library’s vertical navigation track and a tooltip anchored to the visible slot.
