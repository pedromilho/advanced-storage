package pedro.advancedstorage;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.ui.ItemGridSlot;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

/** Edits ghost slots using the same inventory pickup and drop path in each transfer page. */
final class TransferFilterControls {
    static final int FIRST_GRID=-1101,SECOND_GRID=-1102;
    private record Pickup(int section,int slot,String itemId) {}

    private final String session,firstSelector,secondSelector;
    private final Runnable onChange;
    private Pickup pickup;
    private int version;

    TransferFilterControls(String session,String firstSelector,String secondSelector,Runnable onChange) {
        this.session=session;
        this.firstSelector=firstSelector;
        this.secondSelector=secondSelector;
        this.onChange=onChange;
    }

    int version() {return version;}

    void mount(Ref<EntityStore> ref,Store<EntityStore> store,UICommandBuilder commands,UIEventBuilder events,
               String[] first,String[] second) {
        pickup=null;
        version++;
        bindGrid(commands,events,firstSelector,FIRST_GRID);
        bindGrid(commands,events,secondSelector,SECOND_GRID);
        mountInventory(ref,store,commands,events,InventoryComponent.STORAGE_SECTION_ID);
        mountInventory(ref,store,commands,events,InventoryComponent.HOTBAR_SECTION_ID);
        refresh(commands,first,second);
    }

    void refresh(UICommandBuilder commands,String[] first,String[] second) {
        paint(commands,firstSelector,first);
        paint(commands,secondSelector,second);
    }

    private void bindGrid(UICommandBuilder commands,UIEventBuilder events,String selector,int section) {
        commands.set(selector+".InventorySectionId",section);
        bind(events,CustomUIEventBindingType.SlotClicking,selector,"pick",section);
        bind(events,CustomUIEventBindingType.SlotClickPressWhileDragging,selector,"press",section);
        bind(events,CustomUIEventBindingType.Dropped,selector,"drop",section);
        bind(events,CustomUIEventBindingType.DragCancelled,selector,"cancel",section);
    }

    private void bind(UIEventBuilder events,CustomUIEventBindingType type,String selector,String action,int section) {
        events.addEventBinding(type,selector,EventData.of("Action",action).append("Session",session)
            .append("GridVersion",Integer.toString(version)).append("Section",Integer.toString(section)),false);
    }

    private void mountInventory(Ref<EntityStore> ref,Store<EntityStore> store,UICommandBuilder commands,UIEventBuilder events,int section) {
        boolean hotbar=section==InventoryComponent.HOTBAR_SECTION_ID;
        String name=hotbar?"PlayerHotbar":"PlayerItems";
        commands.clear("#"+name+"Host");
        commands.append("#"+name+"Host","AdvancedStorage/ArchiveItemGate"+name+".ui");
        String selector="#"+name;
        bindGrid(commands,events,selector,section);
        var inventory=inventory(ref,store,hotbar);
        var slots=new ItemGridSlot[inventory==null?0:inventory.getCapacity()];
        for(short index=0;index<slots.length;index++) slots[index]=slot(inventory.getItemStack(index));
        commands.set(selector+".Slots",slots);
    }

    void handle(Ref<EntityStore> ref,Store<EntityStore> store,CatalogInput input,UICommandBuilder commands,UIEventBuilder events,
                String[] first,String[] second) {
        handle(ref,store,input,commands,events,first,second,0);
    }

    void handle(Ref<EntityStore> ref,Store<EntityStore> store,CatalogInput input,UICommandBuilder commands,UIEventBuilder events,
                String[] first,String[] second,int activeFilter) {
        if(input.gridVersion==null||input.gridVersion!=version) return;
        if(input.action.equals("cancel")) {pickup=null;return;}
        if(input.section==null||input.slot==null||input.slot<0) return;
        boolean filter=input.section==FIRST_GRID||input.section==SECOND_GRID;
        var slots=input.section==SECOND_GRID?second:first;
        String selector=input.section==SECOND_GRID?secondSelector:firstSelector;
        if(input.action.equals("pick")) {
            if(input.shift&&activeFilter!=0) {
                quickMove(ref,store,commands,first,second,activeFilter,input.section,input.slot);
                return;
            }
            if(filter) {
                if(input.right&&pickup==null&&input.sourceSection==null&&input.sourceSlot==null) {
                    setFilter(commands,selector,slots,input.slot,"");
                }
            } else {
                pickup=null;
                var item=sourceItem(ref,store,input.section,input.slot);
                if(!ItemStack.isEmpty(item)&&matches(input.itemId,item)) pickup=new Pickup(input.section,input.slot,item.getItemId());
            }
            return;
        }
        if(!input.action.equals("press")&&!input.action.equals("drop")) return;
        var previous=pickup;
        pickup=null;
        if((input.sourceSection==null)!=(input.sourceSlot==null)) return;
        if(input.sourceSection==null&&previous==null) return;
        int from=input.sourceSection!=null?input.sourceSection:previous.section();
        int sourceSlot=input.sourceSlot!=null?input.sourceSlot:previous.slot();
        var item=sourceItem(ref,store,from,sourceSlot);
        if(ItemStack.isEmpty(item)||!matches(input.itemId,item)
            ||input.sourceSection==null&&!previous.itemId().equals(item.getItemId())) return;
        if(!filter&&input.action.equals("press")&&input.section==from&&input.slot==sourceSlot&&input.right) {
            pickup=new Pickup(from,sourceSlot,item.getItemId());
            return;
        }
        if(filter) setFilter(commands,selector,slots,input.slot,item.getItemId());
        // End the held-item preview if a click completed the drag or it landed back in the inventory.
        if(input.action.equals("press")||!filter) mountInventory(ref,store,commands,events,from);
    }

    boolean quickMove(Ref<EntityStore> ref,Store<EntityStore> store,UICommandBuilder commands,String[] first,String[] second,
                      int activeFilter,int section,int slot) {
        if(section!=activeFilter&&section!=InventoryComponent.STORAGE_SECTION_ID&&section!=InventoryComponent.HOTBAR_SECTION_ID)
            return false;
        pickup=null;
        var slots=activeFilter==FIRST_GRID?first:second;
        String selector=activeFilter==FIRST_GRID?firstSelector:secondSelector;
        if(section==activeFilter) {
            setFilter(commands,selector,slots,slot,"");
        } else {
            var item=sourceItem(ref,store,section,slot);
            if(!ItemStack.isEmpty(item)&&!ItemTransferSettings.matches(slots,item.getItemId())) {
                for(int index=0;index<slots.length;index++) if(slots[index].isEmpty()) {
                    setFilter(commands,selector,slots,index,item.getItemId());
                    break;
                }
            }
        }
        return true;
    }

    private void setFilter(UICommandBuilder commands,String selector,String[] filters,int index,String id) {
        if(index<0||index>=filters.length||id.equals(filters[index])) return;
        filters[index]=id;
        onChange.run();
        paint(commands,selector,filters);
    }

    private static boolean matches(String expected,ItemStack item) {return expected==null||expected.equals(item.getItemId());}

    private static void paint(UICommandBuilder commands,String selector,String[] filters) {
        var slots=new ItemGridSlot[filters.length];
        for(int index=0;index<slots.length;index++) {
            String id=filters[index];
            var item=id.isEmpty()?null:Item.getAssetMap().getAsset(id);
            slots[index]=slot(item==null||item==Item.UNKNOWN?null:new ItemStack(id,1));
        }
        commands.set(selector+".Slots",slots);
    }

    static ItemGridSlot slot(ItemStack item) {
        var slot=new ItemGridSlot();
        if(!ItemStack.isEmpty(item)) ItemPreview.set(slot,item,item.getQuantity());
        slot.setActivatable(true);
        return slot;
    }

    private static ItemStack sourceItem(Ref<EntityStore> ref,Store<EntityStore> store,int section,int slot) {
        boolean hotbar=section==InventoryComponent.HOTBAR_SECTION_ID;
        if(!hotbar&&section!=InventoryComponent.STORAGE_SECTION_ID) return null;
        var inventory=inventory(ref,store,hotbar);
        return inventory==null||slot<0||slot>=inventory.getCapacity()?null:inventory.getItemStack((short)slot);
    }

    private static ItemContainer inventory(Ref<EntityStore> ref,Store<EntityStore> store,boolean hotbar) {
        if(ref==null||store==null) return null;
        if(hotbar) {
            var inventory=store.getComponent(ref,InventoryComponent.Hotbar.getComponentType());
            return inventory==null?null:inventory.getInventory();
        }
        var inventory=store.getComponent(ref,InventoryComponent.Storage.getComponentType());
        return inventory==null?null:inventory.getInventory();
    }
}
