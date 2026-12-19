package pedro.advancedstorage;

import com.hypixel.hytale.server.core.asset.type.item.config.ItemQuality;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.ui.ItemGridSlot;
import com.hypixel.hytale.server.core.ui.Value;
import java.util.Set;

final class ItemPreview {
    private static final String STYLES="AdvancedStorage/Library/ItemGridStyles.ui";
    private static final Set<String> BACKGROUNDS=Set.of("SlotCommon","SlotDeveloper","SlotEpic","SlotJunk",
        "SlotLegendary","SlotRare","SlotTool","SlotUncommon");
    private ItemPreview() {}

    // CustomUI's ClientItemStack rejects QualityOverride and server metadata such as BlockState.
    // Rebuild only the display fields. Inventory operations must keep using the original stack.
    static void set(ItemGridSlot slot,ItemStack item,int quantity) {
        slot.setItemStack(new ItemStack(item.getItemId(),quantity,item.getDurability(),item.getMaxDurability(),null));
        if(item.getQualityIndex()==item.getItem().getQualityIndex()) return;

        // The client would otherwise paint the item's default rarity over the custom background.
        var quality=ItemQuality.getAssetMap().getAsset(item.getQualityIndex());
        if(quality==null) return;
        String texture=item.getItem().hasBlockType()?quality.getBlockSlotTexture():quality.getSlotTexture();
        if(texture==null || !texture.startsWith("UI/ItemQualities/Slots/") || !texture.endsWith(".png")) return;
        String background=texture.substring(texture.lastIndexOf('/')+1,texture.length()-4);
        if(!BACKGROUNDS.contains(background)) return;
        slot.setBackground(Value.ref(STYLES,background));
        slot.setSkipItemQualityBackground(true);
    }
}
