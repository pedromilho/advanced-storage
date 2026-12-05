package pedro.advancedstorage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.inventory.transaction.ItemStackTransaction;
import com.hypixel.hytale.server.core.inventory.transaction.MoveTransaction;
import com.hypixel.hytale.server.core.universe.world.World;
import java.util.*;
import java.util.function.*;

/** Native chest slots backed by seals. Visible stacks refill from the network after transfers. */
public final class CatalogContainer extends SafeItemContainer {
    static final int COLUMNS=9;
    static final int WINDOW_ROWS=7;
    static final int SLOT_PITCH=60;
    private static final int MAX_DISPLAY_SLOTS=(Short.MAX_VALUE-1)/COLUMNS*COLUMNS;
    final World world;
    final StorageNetwork.Pos origin;
    ItemStack[] identities;
    ItemStack[] baseline;
    StorageNetwork network;
    int writing;
    boolean refreshing;
    boolean retainingSlots;
    private long networkScans;
    private int projectionReads;
    CatalogView view;
    final BooleanSupplier access;
    final Predicate<ItemStack> depositAllowed;
    public pedro.advancedstorage.ui.GridViewport viewport;
    public void enableViewport(int rows){
        if(writing!=0)throw new IllegalStateException("Transfer in progress");
        viewport=new pedro.advancedstorage.ui.GridViewport(COLUMNS,rows);capacity=(short)(viewport.capacity()+1);
        items=new ItemStack[capacity];identities=new ItemStack[capacity];refresh();
    }
    int depositSlot() {return capacity-1;}

    int displaySlotCount(ItemStack[] snapshot) {
        if(viewport!=null) return depositSlot();
        int last=Math.max(0,snapshot.length-1);
        while(last>0 && ItemStack.isEmpty(snapshot[last-1])) last--;
        return Math.max(WINDOW_ROWS,Math.ceilDiv(last,COLUMNS))*COLUMNS;
    }
    public boolean scrollTo(int row){
        if(writing!=0)throw new IllegalStateException("Transfer in progress");
        if(viewport==null||!viewport.setFirstRow(row))return false;
        Arrays.fill(identities,null);refresh();return true;
    }
    ItemStack[] snapshot() {refresh();return items.clone();}
    /** Repack the visible list between gestures; native transfers retain stable source slots. */
    public boolean refreshOrder() {
        if(writing!=0) return false;
        Arrays.fill(identities,null);
        return refresh();
    }
    public void setView(CatalogView view) {
        if(writing!=0) throw new IllegalStateException("Cannot reorder during a transfer");
        if(viewport!=null)viewport.setFirstRow(0);
        this.view=view;Arrays.fill(identities,null);refresh();
    }
    public CatalogContainer(World world,StorageNetwork.Pos origin) {
        this(world,origin,CatalogView.DEFAULT);
    }
    public CatalogContainer(World world,StorageNetwork.Pos origin,CatalogView view) {
        this(world,origin,view,()->true);
    }
    public CatalogContainer(World world,StorageNetwork.Pos origin,CatalogView view,BooleanSupplier access) {
        this(world,origin,view,access,item->true);
    }
    public CatalogContainer(World world,StorageNetwork.Pos origin,CatalogView view,BooleanSupplier access,Predicate<ItemStack> depositAllowed) {
        super((short)(WINDOW_ROWS*COLUMNS+1));
        this.world=world;this.origin=origin;this.view=view;this.access=access;this.depositAllowed=depositAllowed;identities=new ItemStack[capacity];refresh();
    }
    public boolean refresh() {
        if(world==null || writing>0 || refreshing || projectionReads>0) return false;
        refreshing=true;
        try {
            networkScans++;
            network=StorageNetwork.scan(world,origin);
            if(!access.getAsBoolean())network.invalid=true;
            var old=items.clone();
            var entries=network.active()?view.select(network.contents()):new ArrayList<StorageNetwork.StoredItem>();
            if(viewport!=null && !retainingSlots){
                viewport.setItemCount(entries.size());int start=Math.min(entries.size(),viewport.start());
                entries=new ArrayList<>(entries.subList(start,Math.min(entries.size(),start+viewport.capacity())));
            }
            int needed=viewport==null
                ?Math.max(WINDOW_ROWS,Math.ceilDiv(Math.min(entries.size(),MAX_DISPLAY_SLOTS),COLUMNS))*COLUMNS+1
                :viewport.capacity()+1;
            if(needed>capacity) {
                capacity=(short)needed;items=Arrays.copyOf(items,needed);identities=Arrays.copyOf(identities,needed);
            }
            // Keep one slot outside the displayed rows for deposits onto any item or empty cell.
            int visibleSlots=depositSlot();
            var remaining=new long[entries.size()];
            var represented=new boolean[entries.size()];
            var indicesByItem=new HashMap<String,List<Integer>>();
            for(int i=0;i<entries.size();i++) {
                var entry=entries.get(i);
                remaining[i]=entry.count;
                indicesByItem.computeIfAbsent(entry.template.getItemId(),ignored->new ArrayList<>()).add(i);
            }
            Arrays.fill(items,null);
            // Keep existing slot identities stable while other players use the same network.
            for(int slot=0;slot<visibleSlots;slot++) {
                var identity=identities[slot];
                if(identity==null) continue;
                for(int i:indicesByItem.getOrDefault(identity.getItemId(),List.of())) {
                    if(remaining[i]<=0 || !entries.get(i).template.isStackableWith(identity)) continue;
                    int quantity=(int)Math.min(remaining[i],Math.max(1,identity.getItem().getMaxStack()));
                    items[slot]=identity.withQuantity(quantity);
                    remaining[i]-=quantity;
                    represented[i]=true;
                    break;
                }
            }
            int nextFree=0;
            for(int i=0;!retainingSlots && i<entries.size();i++) {
                var entry=entries.get(i);
                if(remaining[i]==0 || represented[i]) continue;
                while(nextFree<visibleSlots && !ItemStack.isEmpty(items[nextFree])) nextFree++;
                if(nextFree==visibleSlots) break;
                identities[nextFree]=entry.template;
                items[nextFree]=entry.template.withQuantity((int)Math.min(remaining[i],Math.max(1,entry.template.getItem().getMaxStack())));
                nextFree++;
            }
            itemsCount=(int)Arrays.stream(items).filter(s->!ItemStack.isEmpty(s)).count();
            return !Arrays.equals(old,items);
        } finally {refreshing=false;}
    }
    private void begin() {
        super.lockForWrite();
        if(writing==0) {refresh();baseline=items.clone();}
        writing++;
    }
    private void end() {
        try {
            if(--writing==0) {
                if(!Arrays.equals(baseline,items)) network.commitProjection(baseline,items);
                int visibleSlots=depositSlot();
                for(int i=0;i<visibleSlots;i++) if(!ItemStack.isEmpty(items[i])) identities[i]=items[i].withQuantity(1);
            }
        } finally {super.unlockForWrite();}
    }
    @Override protected <V> V writeAction(Supplier<V> action) {
        begin();
        try {return action.get();} finally {end();}
    }
    @Override protected <X,V> V writeAction(Function<X,V> action,X value) {return writeAction(()->action.apply(value));}
    @Override protected void lockForWrite() {begin();}
    @Override protected void unlockForWrite() {end();}
    @Override protected <V> V readAction(Supplier<V> action) {refresh();return super.readAction(action);}
    @Override protected <X,V> V readAction(Function<X,V> action,X value) {refresh();return super.readAction(action,value);}
    @Override public Map<Integer,com.hypixel.hytale.protocol.ItemWithAllMetadata> toProtocolMap() {
        // Native serialization loops through every slot. Scan once for the complete packet,
        // then let each slot read the same projection. No snapshot survives this call.
        refresh();projectionReads++;
        try {return super.toProtocolMap();} finally {projectionReads--;}
    }
    @Override public ItemStack getItemStack(short slot) {refresh();return super.getItemStack(slot);}
    @Override protected MoveTransaction<ItemStackTransaction> internal_moveItemStackFromSlot(short slot,int quantity,ItemContainer target,boolean all,boolean filter) {
        // The client sees the total from the seals, while this projection exposes one transferable stack.
        var stack=getItemStack(slot);
        if(!ItemStack.isEmpty(stack)) quantity=Math.min(quantity,stack.getQuantity());
        return super.internal_moveItemStackFromSlot(slot,quantity,target,all,filter);
    }
    @Override public SimpleItemContainer clone() {refresh();return new SimpleItemContainer(this);}
    @Override protected boolean cantAddToSlot(short slot,ItemStack incoming,ItemStack existing) {
        if(ItemStack.isEmpty(incoming)) return false;
        if(!depositAllowed.test(incoming))return true;
        if(network==null || !network.active() || SealData.capacity(incoming)>0) return true;
        long pending=0;
        if(baseline!=null && writing>0) {
            for(var item:items) if(!ItemStack.isEmpty(item)) pending+=item.getQuantity();
            for(var item:baseline) if(!ItemStack.isEmpty(item)) pending-=item.getQuantity();
        }
        long replaced=!ItemStack.isEmpty(existing) && !existing.isStackableWith(incoming)?existing.getQuantity():0;
        return incoming.getQuantity()>network.capacity()-network.used()-pending+replaced || super.cantAddToSlot(slot,incoming,existing);
    }
    @Override protected boolean cantRemoveFromSlot(short slot) {return !network.active() || super.cantRemoveFromSlot(slot);}
}
