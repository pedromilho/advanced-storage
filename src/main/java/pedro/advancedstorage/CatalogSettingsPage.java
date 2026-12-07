package pedro.advancedstorage;

import com.hypixel.hytale.builtin.crafting.component.CraftingManager;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.*;
import com.hypixel.hytale.protocol.SmartMoveType;
import com.hypixel.hytale.protocol.packets.interface_.*;
import com.hypixel.hytale.protocol.packets.inventory.SmartMoveItemStack;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.pages.InteractiveCustomUIPage;
import com.hypixel.hytale.server.core.entity.entities.player.windows.*;
import com.hypixel.hytale.server.core.inventory.*;
import com.hypixel.hytale.server.core.inventory.container.*;
import com.hypixel.hytale.server.core.modules.entity.player.PlayerSettings;
import com.hypixel.hytale.server.core.ui.ItemGridSlot;
import com.hypixel.hytale.server.core.ui.Anchor;
import com.hypixel.hytale.server.core.ui.PatchStyle;
import com.hypixel.hytale.server.core.ui.Value;
import com.hypixel.hytale.server.core.ui.builder.*;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.*;
import java.util.concurrent.*;

/** Common.ui styling, live inventory grids and explicit native transaction routing in one screen. */
public final class CatalogSettingsPage extends InteractiveCustomUIPage<CatalogInput> {
    static final com.hypixel.hytale.logger.HytaleLogger LOGGER=com.hypixel.hytale.logger.HytaleLogger.forEnclosingClass();
    int traceRemaining=160;
    static final Map<UUID,CatalogSettingsPage> OPEN=new ConcurrentHashMap<>();
    static final Map<UUID,Set<Integer>> RECENTLY_CLOSED=new ConcurrentHashMap<>();
    static final BuilderCodec<CatalogInput> CODEC=BuilderCodec.builder(CatalogInput.class,CatalogInput::new).build();
    final World world;
    final StorageNetwork.Pos origin;
    final ContainerBlockWindow window;
    final TravelerLinks.Session remote;
    final ContainerBlockWindow benchWindow;
    final BenchSocketsContainer benchSlots;
    final StorageNetwork.Pos benchOrigin;
    NetworkBenches.Station selectedBench;
    private List<CatalogRecipeTabs.TieredRecipe> recipes=List.of();
    private CatalogRecipeTabs.TieredRecipe selectedRecipe;
    private static final int RECIPE_TABS_HEIGHT=62;
    private static final int RECIPE_TABS_PER_PAGE=10;
    private static final String RECIPE_GRID_UI="AdvancedStorage/Library/RecipeGrid.ui";
    private static final String RECIPE_SCROLL_UI="AdvancedStorage/Library/RecipeScroll.ui";
    private static final Value<PatchStyle> EMPTY_RECIPE_SLOT=Value.ref(RECIPE_GRID_UI,"EmptyRecipeSlot");
    private List<CatalogRecipeTabs.Tab> recipeTabs=List.of();
    private UUID recipeTabStation;
    private int recipeTabVersion;
    private int selectedRecipeTab;
    private int recipeTabPage;
    private int renderedRecipeTabPage=-1;
    private static final int RECIPE_BATCH_SIZE=10;
    private int displayedCraftBatch;
    static final int SCROLL_SEGMENTS=32;
    static final int BENCH_COLUMNS=5;
    static final int BENCH_SLOT_PITCH=52;
    static final int BENCH_LEFT_INSET=104;
    static final int RECIPE_GRID_WIDTH=536;
    private CatalogMouseControls mouseControls;
    private CatalogRecipeLayout recipeLayout;
    private CatalogRecipeLayout.Cell[] mountedRecipeSlots;
    private StorageNetwork.RecipeStock layoutStock;
    private RecipeAccess layoutAccess;
    private int layoutTier;
    String benchFingerprint="",recipeFingerprint="";
    final List<java.util.function.Consumer<UIEventBuilder>> pendingBenchBindings=new ArrayList<>();
    final CatalogContainer catalog;
    final ItemContainer stored;
    final boolean archive;
    final String role;
    final ItemContainer inventory,hotbar,backpack;
    final String session=UUID.randomUUID().toString();
    CatalogView view;
    CatalogGestures gestures;
    final StorageTooltip tooltip=new StorageTooltip();
    boolean active;
    String notice="";
    boolean closing,dismissed;
    final Set<String> observedPackets=ConcurrentHashMap.newKeySet();
    final Map<Integer,Integer> gridVersions=new HashMap<>();
    final Map<Integer,ItemStack[]> mounted=new HashMap<>();
    final Map<String,String> labels=new HashMap<>();
    long mountedTotals=Long.MIN_VALUE;
    List<StorageNetwork.StoredItem> displayedNetworkTotals=List.of();
    com.hypixel.hytale.event.EventRegistration<?,?> windowClosed;
    public CatalogSettingsPage(PlayerRef player,World world,StorageNetwork.Pos origin) {
        this(player,world,origin,new ContainerBlockWindow(origin.x(),origin.y(),origin.z(),0,
            com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType.getAssetMap().getAsset("AdvancedStorage_Runic_Catalog"),
            new CatalogContainer(world,origin,preference(player))),new SimpleItemContainer((short)36),new SimpleItemContainer((short)9),null);
    }
    public CatalogSettingsPage(PlayerRef player,World world,StorageNetwork.Pos origin,ContainerBlockWindow window,ItemContainer inventory,ItemContainer hotbar,ItemContainer backpack) {
        this(player,world,origin,window,inventory,hotbar,backpack,null);
    }
    public CatalogSettingsPage(PlayerRef player,World world,StorageNetwork.Pos origin,ContainerBlockWindow window,ItemContainer inventory,ItemContainer hotbar,ItemContainer backpack,TravelerLinks.Session remote) {
        super(player,CustomPageLifetime.CanDismissOrCloseThroughInteraction,CODEC);
        this.remote=remote;
        this.world=world;this.origin=origin;this.window=window;this.stored=window.getItemContainer();this.catalog=stored instanceof CatalogContainer c?c:null;
        if(catalog!=null && CatalogMouseControls.clientPid(player)>0) catalog.enableViewport(CatalogContainer.WINDOW_ROWS);
        this.archive=catalog==null;this.role=archive?"Archive":"Catalog";
        this.inventory=inventory;this.hotbar=hotbar;this.backpack=backpack;view=archive?CatalogView.DEFAULT:catalog.view;
        var candidates=archive?List.<StorageNetwork.Pos>of():StorageNetwork.scan(world,origin).catalogs;
        benchOrigin=archive?null:remote==null?origin:candidates.stream().findFirst().orElse(null);
        benchSlots=benchOrigin==null?null:new BenchSocketsContainer(world,benchOrigin);
        benchWindow=benchSlots==null?null:new ContainerBlockWindow(benchOrigin.x(),benchOrigin.y(),benchOrigin.z(),0,
            com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType.getAssetMap().getAsset("AdvancedStorage_Runic_Catalog"),benchSlots) {
                @Override public boolean validate(Ref<EntityStore> actor,ComponentAccessor<EntityStore> accessor){return canAccess(actor)&&StorageNetwork.scan(world,origin).catalogs.contains(benchOrigin);}
            };
    }
    private boolean clientStorageScroll() {return catalog!=null && catalog.viewport==null;}

    private static void mountClientStorageScroll(UICommandBuilder commands) {
        commands.clear("#StoredHost");
        commands.append("#StoredHost","AdvancedStorage/Library/NetworkScroll.ui");
    }

    Window[] windows(){return benchWindow==null?new Window[]{window}:new Window[]{window,benchWindow};}
    static CatalogView preference(PlayerRef player) {
        return player == null ? CatalogView.DEFAULT : AdvancedStoragePlugin.catalogPreferences.get(player.getUuid());
    }
    void bind(UIEventBuilder events,CustomUIEventBindingType type,String selector,String action,Integer grid) {
        bind(events,type,selector,action,grid,null);
    }
    private void bind(UIEventBuilder events,CustomUIEventBindingType type,String selector,String action,Integer grid,Integer slot) {
        var data=EventData.of("Action",action).append("Session",session);
        if(grid!=null) data.append("Section",Integer.toString(grid)).append("GridVersion",Integer.toString(gridVersions.getOrDefault(grid,0)));
        if(slot!=null) data.append("SlotIndex",Integer.toString(slot));
        if(action.equals("search")) data.append("@Search","#Search.Value");
        events.addEventBinding(type,selector,data,false);
    }
    String tooltipLanguage() {return playerRef==null?"en-US":playerRef.getLanguage();}
    void bindGrid(UIEventBuilder events,String selector,int grid) {
        bind(events,CustomUIEventBindingType.SlotClicking,selector,"pick",grid);
        bind(events,CustomUIEventBindingType.SlotDoubleClicking,selector,"double",grid);
        bind(events,CustomUIEventBindingType.SlotClickReleaseWhileDragging,selector,"release",grid);
        bind(events,CustomUIEventBindingType.SlotClickPressWhileDragging,selector,"press",grid);
        bind(events,CustomUIEventBindingType.Dropped,selector,"drop",grid);
        bind(events,CustomUIEventBindingType.DragCancelled,selector,"cancel",grid);
        bind(events,CustomUIEventBindingType.SlotMouseEntered,selector,"enter",grid);
        bind(events,CustomUIEventBindingType.SlotMouseExited,selector,"exit",grid);
    }
    void resetGrid(UICommandBuilder commands,UIEventBuilder events,int grid) {
        String name=switch(grid) {
            case CatalogGestures.NETWORK -> "Stored";
            case CatalogGestures.INVENTORY -> "Inventory";
            case CatalogGestures.HOTBAR -> "Hotbar";
            case CatalogGestures.BENCHES -> "Benches";
            default -> "Backpack";
        };
        gridVersions.merge(grid,1,Integer::sum);
        String host=!archive && grid==CatalogGestures.NETWORK?"#StoredCanvas":"#"+name+"Host";
        commands.clear(host);
        commands.append(host,"AdvancedStorage/"+(archive?"Archive":"Catalog")+name+"Grid.ui");
        if(!archive && grid==CatalogGestures.NETWORK) tooltip.primeNetworkTooltip(commands);
        commands.set("#"+name+".InventorySectionId",gestures.sections.get(grid).nativeId());
        if(archive && grid==CatalogGestures.INVENTORY) setAnchor(commands,"#Inventory",null,((inventory.getCapacity()+8)/9)*60);
        if(archive && grid==CatalogGestures.BACKPACK && backpack!=null) setAnchor(commands,"#Backpack",null,Math.min(180,((backpack.getCapacity()+8)/9)*60));
        bindGrid(events,"#"+name,grid);
        mounted.remove(grid);
    }
    @Override public void build(Ref<EntityStore> ref,UICommandBuilder commands,UIEventBuilder events,Store<EntityStore> store) {
        commands.append(archive?"AdvancedStorage/Archive.ui":"AdvancedStorage/Catalog.ui");
        if(!archive && catalogHeight()>700) {
            setAnchor(commands,"#CatalogFrame",1592,catalogHeight());
            setAnchor(commands,"#CatalogPanel",1120,catalogHeight());
        }
        if(remote!=null)commands.set("#CatalogTitle.Text","TRAVELER'S CATALOG - "+remote.tablet().toString().substring(0,8));
        commands.append("#PageTooltipHost",StorageTooltip.UI_DOCUMENT);
        if(!archive) {
            commands.set("#Search.Value",view.search());
        }
        var sections=new LinkedHashMap<Integer,CatalogGestures.Section>();
        sections.put(CatalogGestures.NETWORK,new CatalogGestures.Section(window.getId(),stored));
        sections.put(CatalogGestures.INVENTORY,new CatalogGestures.Section(InventoryComponent.STORAGE_SECTION_ID,inventory));
        sections.put(CatalogGestures.HOTBAR,new CatalogGestures.Section(InventoryComponent.HOTBAR_SECTION_ID,hotbar));
        if(backpack!=null && backpack.getCapacity()>0) sections.put(CatalogGestures.BACKPACK,new CatalogGestures.Section(InventoryComponent.BACKPACK_SECTION_ID,backpack));
        if(benchWindow!=null)sections.put(CatalogGestures.BENCHES,new CatalogGestures.Section(benchWindow.getId(),benchSlots));
        gestures=new CatalogGestures(sections,new CatalogGestures.Commands() {
            public void move(int from,int slot,int quantity,int to,int targetSlot) {
                if(catalog!=null && to==window.getId() && from!=to) {
                    targetSlot=catalog.depositSlot();
                }
                InventoryUtils.moveItem(ref,from,slot,quantity,to,targetSlot,store);
            }
            public void quickMove(int from,int slot,int quantity) {
                if(benchWindow!=null&&from==benchWindow.getId()) {
                    var item=benchSlots.getItemStack((short)slot);
                    for(int grid:new int[]{CatalogGestures.INVENTORY,CatalogGestures.HOTBAR,CatalogGestures.BACKPACK}){
                        var target=sections.get(grid);if(target==null)continue;
                        for(short i=0;i<target.container().getCapacity();i++){
                            var existing=target.container().getItemStack(i);
                            if(ItemStack.isEmpty(existing)||!ItemStack.isEmpty(item)&&existing.isStackableWith(item)&&existing.getQuantity()<item.getItem().getMaxStack()){
                                InventoryUtils.moveItem(ref,from,slot,1,target.nativeId(),i,store);return;
                            }
                        }
                    }
                    return;
                }
                if(benchWindow!=null&&from!=window.getId()) {
                    var source=sections.values().stream().filter(s->s.nativeId()==from).findFirst().orElse(null);
                    if(source!=null&&NetworkBenches.type(source.container().getItemStack((short)slot))!=null) {
                        for(short target=0;target<benchSlots.getCapacity();target++)if(ItemStack.isEmpty(benchSlots.getItemStack(target))){InventoryUtils.moveItem(ref,from,slot,1,benchWindow.getId(),target,store);return;}
                    }
                }
                if(catalog!=null && from!=window.getId()) {
                    move(from,slot,quantity,window.getId(),catalog.depositSlot());
                    return;
                }
                var settings=store.getComponent(ref,PlayerSettings.getComponentType());
                InventoryUtils.smartMoveItem(ref,from,slot,quantity,SmartMoveType.PutInHotbarOrWindow,settings==null?PlayerSettings.defaults():settings,store);
            }
        },!archive);
        if(!archive) {
        if(clientStorageScroll()) {
            mountClientStorageScroll(commands);
            commands.append("#StoredCanvas","AdvancedStorage/CatalogStoredGrid.ui");
        } else {
            commands.append("#RowControls","AdvancedStorage/Library/RowScroll.ui");
            for(int i=0;i<SCROLL_SEGMENTS;i++) {
                commands.append("#RowTrack","AdvancedStorage/Library/RowTrackSegment.ui");
                String button="#RowTrack["+i+"] #Jump";
                bind(events,CustomUIEventBindingType.Activating,button,"scroll-track/"+i,null);
                bind(events,CustomUIEventBindingType.MouseEntered,button,"pointer-track-enter/"+i,null);
                bind(events,CustomUIEventBindingType.MouseExited,button,"pointer-track-exit/"+i,null);
            }
        }
        tooltip.primeNetworkTooltip(commands);
        bind(events,CustomUIEventBindingType.ValueChanged,"#Search","search",null);
        bind(events,CustomUIEventBindingType.Activating,"#Alphabetical","alphabetical",null);
        bind(events,CustomUIEventBindingType.Activating,"#Quantity","quantity",null);
        bind(events,CustomUIEventBindingType.Activating,"#StorageMode","storage-mode",null);
        for(int slot=0;slot<RECIPE_TABS_PER_PAGE;slot++) {
            bind(events,CustomUIEventBindingType.Activating,"#RecipeTab"+slot,"recipe-tab/"+slot,null);
        }
        bind(events,CustomUIEventBindingType.Activating,"#RecipePrevTabPage","recipe-tab/previous",null);
        bind(events,CustomUIEventBindingType.Activating,"#RecipeNextTabPage","recipe-tab/next",null);
        bind(events,CustomUIEventBindingType.Activating,"#CraftOne","craft-one",null);
        bind(events,CustomUIEventBindingType.Activating,"#CraftTen","craft-ten",null);
        bind(events,CustomUIEventBindingType.Activating,"#DepositAll","deposit-all",null);
        bind(events,CustomUIEventBindingType.Activating,"#StopCraft","stop-craft",null);
        bind(events,CustomUIEventBindingType.Activating,"#UpgradeBench","upgrade-bench",null);
        commands.set("#BenchesGroup.Visible",benchWindow!=null);
        if(benchWindow!=null) {
            resetGrid(commands,events,CatalogGestures.BENCHES);
            for(int i=0;i<NetworkBenches.SLOTS;i++) {
                commands.append("#BenchGhosts","AdvancedStorage/CatalogBenchGhost.ui");
                var anchor=new com.hypixel.hytale.server.core.ui.Anchor();
                anchor.setLeft(com.hypixel.hytale.server.core.ui.Value.of(i%BENCH_COLUMNS*BENCH_SLOT_PITCH+2));
                anchor.setTop(com.hypixel.hytale.server.core.ui.Value.of(i/BENCH_COLUMNS*BENCH_SLOT_PITCH+2));
                anchor.setWidth(com.hypixel.hytale.server.core.ui.Value.of(44));
                anchor.setHeight(com.hypixel.hytale.server.core.ui.Value.of(44));
                commands.setObject("#BenchGhosts["+i+"].Anchor",anchor);
            }
        }
        }
        String[] selectors={"#Stored","#Inventory","#Hotbar","#Backpack"};
        int[] grids={CatalogGestures.NETWORK,CatalogGestures.INVENTORY,CatalogGestures.HOTBAR,CatalogGestures.BACKPACK};
        for(int i=0;i<selectors.length;i++) {
            // ItemGrid's drag controller requires the real native section ID, not our event-envelope key.
            var section=sections.get(grids[i]);
            commands.set(selectors[i]+".InventorySectionId",section==null?InventoryComponent.BACKPACK_SECTION_ID:section.nativeId());
            bindGrid(events,selectors[i],grids[i]);

        }
        bind(events,CustomUIEventBindingType.Dismissing,"#StorageRoot","dismiss",null);
        if(archive) {
            setAnchor(commands,"#InventoryHost",null,((inventory.getCapacity()+8)/9)*60);
            setAnchor(commands,"#Inventory",null,((inventory.getCapacity()+8)/9)*60);
            if(sections.containsKey(CatalogGestures.BACKPACK)) setAnchor(commands,"#Backpack",null,Math.min(180,((backpack.getCapacity()+8)/9)*60));
        }
        commands.set("#BackpackGroup.Visible",sections.containsKey(CatalogGestures.BACKPACK));render(commands);
        pendingBenchBindings.forEach(binding->binding.accept(events));pendingBenchBindings.clear();
        if(playerRef!=null && !active) {
            active=true;OPEN.put(playerRef.getUuid(),this);
            if(!archive) mouseControls=CatalogMouseControls.start(this,playerRef);
            windowClosed=window.registerCloseEvent(event->world.execute(()->{if(active) close();}));
            scheduleRefresh();
        }
    }
    void render(UICommandBuilder commands) {
        if(catalog!=null) {
            if(gestures.holding() || gestures.sweeping()) catalog.refresh();else catalog.refreshOrder();
        } else ((ArchiveContainer)stored).refresh();
        var network=catalog!=null?catalog.network:StorageNetwork.scan(world,origin);
        if(archive) {
            long used=0,capacity=0;int count=0;
            for(short i=0;i<SealData.ARCHIVE_SLOTS;i++) {var seal=stored.getItemStack(i);if(SealData.capacity(seal)>0) {count++;capacity+=SealData.capacity(seal);try {used+=SealData.read(seal).used();} catch(RuntimeException ignored) {}}}
            label(commands,"#ArchiveInfo",String.format(Locale.US,"Storage: %,d / %,d items\nSeals: %d / %d\n%s",used,capacity,count,SealData.ARCHIVE_SLOTS,network.active()?"Network online":"Network offline"));
        } else {
        String selected=view.order().name();
        if(!selected.equals(labels.put("selected-order",selected))) {
            commands.set("#Alphabetical.Disabled",view.order()==CatalogView.Order.ALPHABETICAL);
            commands.set("#Quantity.Disabled",view.order()==CatalogView.Order.QUANTITY);
        }
        String order=view.order()==CatalogView.Order.QUANTITY?"Quantity (highest first)":"Alphabetical (A-Z)";
        flag(commands,"#DepositAll.Disabled",!network.active()||network.used()>=network.capacity());
        label(commands,"#Summary",String.format(Locale.US,"%,d / %,d items  |  %d item types  |  %s  |  %s%s",
            network.used(),network.capacity(),view.select(network.contents()).size(),network.active()?"Network online":"Network offline",
            remote==null?"":remote.status()+"  |  ",order));
        }
        String status=archive?notice:gestures.holding()?"Selected: "+gestures.selectionLabel():notice;
        label(commands,"#Notice",status);
        if(!archive) flag(commands,"#Notice.Visible",!status.isEmpty());
        if(archive) {
            boolean hasNotice=!notice.isEmpty();
            String layout="archive-layout:"+hasNotice;
            if(!layout.equals(labels.put("archive-layout",layout))) {
                commands.set("#Notice.Visible",hasNotice);
                int backpackHeight=backpack==null || backpack.getCapacity()==0?0:26+Math.min(180,((backpack.getCapacity()+8)/9)*60);
                setAnchor(commands,"#ArchiveFrame",630,246+((inventory.getCapacity()+8)/9)*60+backpackHeight+(hasNotice?26:0));
            }
        }
        // The native drag owns the cursor; confirmed slot values must still paint during a sweep.
        gestures.capture();
        var totals=network.contents();
        if(!archive) displayedNetworkTotals=totals;
        long fingerprint=1;
        for(var entry:totals) fingerprint=31*fingerprint+entry.template.hashCode()+entry.count;
        if(fingerprint!=mountedTotals) {mounted.remove(CatalogGestures.NETWORK);mountedTotals=fingerprint;}
        fill(commands,"#Stored",CatalogGestures.NETWORK,archive?null:totals);
        fill(commands,"#Inventory",CatalogGestures.INVENTORY,null);
        fill(commands,"#Hotbar",CatalogGestures.HOTBAR,null);
        fill(commands,"#Backpack",CatalogGestures.BACKPACK,null);
        if(!archive){if(benchSlots!=null)fill(commands,"#Benches",CatalogGestures.BENCHES,null);renderBenches(commands);}
        if(!archive && !clientStorageScroll() && selectedBench==null) renderScrollbar(commands);
        tooltip.render(this,commands);
    }

    pedro.advancedstorage.ui.ScrollRail scrollRail() {
        var viewport=catalog.viewport;
        return new pedro.advancedstorage.ui.ScrollRail(viewport.capacity()/9,viewport.maxFirstRow(),viewport.firstRow());
    }

    private void renderScrollbar(UICommandBuilder commands) {
        var rail=scrollRail();
        boolean canScroll=rail.maxFirstRow()>0;
        flag(commands,"#RowControls.Visible",canScroll);
        if(!canScroll) return;
        String thumbPosition=rail.thumbTop()+":"+rail.thumbHeight();
        if(!Objects.equals(labels.put("scroll-thumb",thumbPosition),thumbPosition)) {
            var anchor=new com.hypixel.hytale.server.core.ui.Anchor();
            anchor.setLeft(com.hypixel.hytale.server.core.ui.Value.of(0));
            anchor.setRight(com.hypixel.hytale.server.core.ui.Value.of(0));
            anchor.setTop(com.hypixel.hytale.server.core.ui.Value.of(rail.thumbTop()));
            anchor.setHeight(com.hypixel.hytale.server.core.ui.Value.of(rail.thumbHeight()));
            commands.setObject("#RowThumb.Anchor",anchor);
        }
    }

    void scrollToRow(int requestedRow) {
        if(!active || selectedBench!=null || clientStorageScroll()) return;
        var ref=playerRef.getReference();
        if(ref==null || !ref.isValid()) return;
        var player=ref.getStore().getComponent(ref,Player.getComponentType());
        if(player==null || player.getPageManager().getCustomPage()!=this || !canAccess(ref)) return;

        var viewport=catalog.viewport;
        int previous=viewport.firstRow();
        int row=Math.max(0,Math.min(viewport.maxFirstRow(),requestedRow));
        if(row==previous) return;
        var commands=new UICommandBuilder();
        var events=new UIEventBuilder();

        // Drag selections are snapshots. Cancel before rebinding visible indices to new items.
        var sourceGrid=gestures.cancelForScroll();
        if(sourceGrid!=null && sourceGrid!=CatalogGestures.NETWORK) {
            resetGrid(commands,events,sourceGrid);
        }
        if(catalog.scrollTo(row)) {
            resetGrid(commands,events,CatalogGestures.NETWORK);
        }
        notice="";
        render(commands);
        flush(commands,events);
        trace("scroll row="+previous+" -> "+viewport.firstRow()+" / "+viewport.maxFirstRow());
    }

    void stopMouseControls() {
        if(mouseControls!=null) {
            mouseControls.close();
            mouseControls=null;
        }
    }

    record BenchEntry(StorageNetwork.Pos pos,short slot,ItemStack item){}
    private CatalogRecipeLayout.Cell recipeCell(int slot) {
        if(selectedBench==null || mountedRecipeSlots==null || slot<0 || slot>=mountedRecipeSlots.length) return null;
        return mountedRecipeSlots[slot];
    }
    List<BenchEntry> benchEntries() {
        var entries=new ArrayList<BenchEntry>();
        for(var pos:catalog.network.catalogs) {
            var container=NetworkBenches.inventory(world,pos,false);
            if(container==null) continue;
            for(short slot=0;slot<container.getCapacity();slot++) {
                var item=container.getItemStack(slot);
                if(NetworkBenches.type(item)!=null) entries.add(new BenchEntry(pos,slot,item));
            }
        }
        return entries;
    }
    void renderBenches(UICommandBuilder commands) {
        if(selectedBench!=null&&(!selectedBench.valid()||!catalog.network.catalogs.contains(selectedBench.pos))){selectedBench=null;selectedRecipe=null;recipeFingerprint="";}
        var entries=benchEntries();String fingerprint=entries.stream().map(e->e.pos+":"+e.slot+":"+e.item.getItemId()).toList()+"/"+(selectedBench==null?"storage":selectedBench.pos+":"+selectedBench.slot);
        if(!fingerprint.equals(benchFingerprint)) {
            benchFingerprint=fingerprint;commands.clear("#BenchList");pendingBenchBindings.clear();
            for(int i=0;i<entries.size();i++){
                var e=entries.get(i);String row="#BenchList["+i+"]";
                commands.append("#BenchList","AdvancedStorage/BenchButton.ui");commands.set(row+" #Icon.ItemId",e.item.getItemId());commands.set(row+" #Name.Text",NetworkBenches.display(e.item));
                commands.set(row+" #Select.Disabled",selectedBench!=null&&selectedBench.pos.equals(e.pos)&&selectedBench.slot==e.slot);
                pendingBenchBindings.add(events->bind(events,CustomUIEventBindingType.Activating,row+" #Select","bench/"+e.pos.x()+"/"+e.pos.y()+"/"+e.pos.z()+"/"+e.slot,null));
            }
        }
        boolean crafting=selectedBench!=null;
        flag(commands,"#RecipePanel.Visible",crafting);flag(commands,"#StoredHost.Visible",!crafting);flag(commands,"#StorageMode.Disabled",!crafting);
        if(crafting && !clientStorageScroll()) flag(commands,"#RowControls.Visible",false);
        flag(commands,"#StoredLabel.Visible",!crafting);
        if(!crafting) return;
        var installed=NetworkBenches.inventory(world,selectedBench.pos,false).getItemStack(selectedBench.slot);
        boolean salvager=selectedBench.salvager();
        label(commands,"#CraftOne",salvager?"Salvage":"Craft");
        flag(commands,"#UpgradeBench.Visible",!salvager);
        renderRecipeTabs(commands,installed);
        String query=view.search().toLowerCase(Locale.ROOT);
        String recipeKey=recipeTabVersion+"/"+selectedRecipeTab+"/"+query;
        if(!recipeKey.equals(recipeFingerprint)){
            var categoryRecipes=recipeTabs.get(selectedRecipeTab).recipes();
            recipes=query.isEmpty()?categoryRecipes:categoryRecipes.stream()
                .filter(recipe->CatalogView.name(NetworkBenches.recipeIcon(recipe.recipe(),salvager)).toLowerCase(Locale.ROOT).contains(query))
                .toList();
            recipeFingerprint=recipeKey;selectedRecipe=null;
            recipeLayout=null;
            mountedRecipeSlots=null;
        }
        var networkStock=catalog.network.recipeStock();
        var stock=salvager?networkStock:networkStock.withInventory(craftIngredients());
        var ref=playerRef.getReference();
        var player=ref!=null && ref.isValid()?ref.getStore().getComponent(ref,Player.getComponentType()):null;
        var access=recipeAccess(player);
        int tier=selectedBench.tier();
        if(recipeLayout==null || tier!=layoutTier || !stock.equals(layoutStock) || !access.equals(layoutAccess)) {
            recipeLayout=CatalogRecipeLayout.arrange(recipes,tier,entry->recipeBlocker(entry,access)==null
                && stock.online() && (access.creative() && !salvager || stock.availability(CraftingManager.getInputMaterials(entry.recipe()),1).craftable()==1));
            layoutTier=tier;
            layoutStock=stock;
            layoutAccess=access;
        }
        renderRecipeGrid(commands,salvager);
        var recipe=selectedRecipe==null?null:selectedRecipe.recipe();
        label(commands,"#RecipeName",recipe==null?(salvager?"Select an item to salvage":"Select a recipe")
            :(salvager?"Salvage ":"")+CatalogView.name(NetworkBenches.recipeIcon(recipe,salvager)));
        renderBenchRequirements(commands,recipe,salvager,stock,networkStock,access);
    }

    private ItemContainer craftIngredients() {
        return backpack==null?new CombinedItemContainer(inventory,hotbar):new CombinedItemContainer(inventory,hotbar,backpack);
    }

    private void renderRecipeGrid(UICommandBuilder commands,boolean salvager) {
        var cells=recipeLayout.slots();
        if(Arrays.equals(mountedRecipeSlots,cells)) return;
        var slots=new ItemGridSlot[cells.length];
        var previews=new ItemStack[cells.length];
        for(int i=0;i<slots.length;i++) {
            var slot=new ItemGridSlot();
            var cell=cells[i];
            if(cell==null) slot.setBackground(EMPTY_RECIPE_SLOT);
            else {
                // CustomUI previews cannot decode server-side recipe metadata such as BlockState.
                var stack=NetworkBenches.recipeIcon(cell.entry().recipe(),salvager);
                slot.setItemStack(stack.withMetadata((org.bson.BsonDocument)null));
                slot.setItemUncraftable(cell.state()==CatalogRecipeLayout.State.UNAVAILABLE);
                slot.setActivatable(true);
                previews[i]=stack;
            }
            slots[i]=slot;
        }
        if(mountedRecipeSlots==null) {
            commands.clear("#RecipesHost");
            commands.append("#RecipesHost",RECIPE_SCROLL_UI);
        } else commands.clear("#RecipeCanvas");
        commands.append("#RecipeCanvas",RECIPE_GRID_UI);
        commands.set("#Recipes.Slots",slots);
        mountedRecipeSlots=cells.clone();
        gridVersions.merge(CatalogGestures.RECIPES,1,Integer::sum);
        tooltip.invalidate(commands);
        if(previews.length>0) {
            commands.set("#Recipes.HitTestVisible",false);
            mountRecipeButtons(commands,previews);
        }

        setAnchor(commands,"#RecipeContent",RECIPE_GRID_WIDTH,recipeContentHeight());
        int dividerRow=recipeLayout.dividerRow();
        int regularRows=recipeLayout.regularRows();
        boolean showColumns=regularRows>0;
        commands.set("#RecipeReadyLabel.Visible",showColumns);
        commands.set("#RecipeUnavailableLabel.Visible",showColumns);
        commands.set("#RecipeTierLabel.Visible",!showColumns);
        commands.set("#RecipeReadyLabel.Text",salvager?"Ready to salvage":"Ready to craft");
        commands.set("#RecipeTierLabel.Text",cells.length==0?"No recipes in this category":"Higher tier required");
        setRecipeGuide(commands,"#RecipeDivider",showColumns,CatalogRecipeLayout.DIVIDER_X,0,1,
            regularRows*CatalogRecipeLayout.SLOT_PITCH-4);
        setRecipeGuide(commands,"#RecipeTierGuide",dividerRow>=0,0,dividerRow*CatalogRecipeLayout.SLOT_PITCH,RECIPE_GRID_WIDTH,56);
    }

    private void mountRecipeButtons(UICommandBuilder commands,ItemStack[] previews) {
        // The client positions each button's tooltip using the position of the scrolled slot.
        var buttons=new StringBuilder("Group { Anchor: (Full: 0);\n");
        int pitch=CatalogRecipeLayout.SLOT_PITCH;
        int columns=CatalogRecipeLayout.COLUMNS;
        for(int slot=0;slot<previews.length;slot++) {
            if(previews[slot]==null) continue;
            buttons.append("Button #RecipeSlot").append(slot).append(" { Anchor: (Left: ")
                .append(slot%columns*pitch).append(", Top: ").append(slot/columns*pitch)
                .append(", Width: 56, Height: 56); HitTestVisible: true; TextTooltipShowDelay: 0.15; }\n");
        }
        commands.appendInline("#RecipeCanvas",buttons.append('}').toString());
        var buttonStyle=Value.ref(RECIPE_SCROLL_UI,"RecipeButtonStyle");
        String language=tooltipLanguage();
        for(int slot=0;slot<previews.length;slot++) {
            if(previews[slot]==null) continue;
            String selector="#RecipeSlot"+slot;
            var tooltipContent=StorageTooltip.content(previews[slot],language,null);
            commands.set(selector+".Style",buttonStyle);
            commands.set(selector+".TextTooltipStyle",Value.ref(StorageTooltip.UI_DOCUMENT,"ItemTooltip"+tooltipContent.skin()));
            commands.set(selector+".TooltipTextSpans",StorageTooltip.itemText(previews[slot],tooltipContent));
            int recipeSlot=slot;
            pendingBenchBindings.add(events->bind(events,CustomUIEventBindingType.Activating,selector,"recipe",
                CatalogGestures.RECIPES,recipeSlot));
        }
    }

    private void setRecipeGuide(UICommandBuilder commands,String selector,boolean visible,int left,int top,int width,int height) {
        commands.set(selector+".Visible",visible);
        if(!visible) return;
        var anchor=new Anchor();
        anchor.setLeft(Value.of(left));anchor.setTop(Value.of(top));
        anchor.setWidth(Value.of(width));anchor.setHeight(Value.of(height));
        commands.setObject(selector+".Anchor",anchor);
    }

    private record RecipeAccess(Set<String> knownRecipes,int memories,boolean creative) {}

    private static boolean isCreative(Player player) {
        return player!=null && player.getGameMode()==com.hypixel.hytale.protocol.GameMode.Creative;
    }
    private static boolean isCreative(Ref<EntityStore> ref) {
        return ref.isValid() && isCreative(ref.getStore().getComponent(ref,Player.getComponentType()));
    }

    private RecipeAccess recipeAccess(Player player) {
        int memories=com.hypixel.hytale.builtin.adventure.memories.MemoriesPlugin.get().getMemoriesLevel(world.getGameplayConfig());
        return new RecipeAccess(player==null?Set.of():Set.copyOf(player.getPlayerConfigData().getKnownRecipes()),memories,isCreative(player));
    }

    private String recipeBlocker(CatalogRecipeTabs.TieredRecipe entry,RecipeAccess access) {
        var recipe=entry.recipe();
        if(entry.requiredTier()>selectedBench.tier()) return "Requires bench tier "+entry.requiredTier();
        var output=recipe.getPrimaryOutput();
        if(recipe.isKnowledgeRequired() && (output==null || !access.knownRecipes().contains(output.getItemId()))) return "Recipe not learned";
        if(access.memories()<recipe.getRequiredMemoriesLevel()) return "Requires higher Memories level";
        if(!selectedBench.allowed(recipe)) return "Recipe requires a bench augment";
        return null;
    }

    private void renderBenchRequirements(UICommandBuilder commands,
            CraftingRecipe recipe,boolean salvager,StorageNetwork.RecipeStock stock,StorageNetwork.RecipeStock networkStock,
            RecipeAccess access) {
        boolean hasUpgrade=selectedBench.hasUpgrade();
        var ingredients=new StringJoiner("\n");
        String blocker=selectedRecipe==null?null:recipeBlocker(selectedRecipe,access);
        displayedCraftBatch=0;
        if(recipe!=null) {
            if(access.creative() && !salvager) {
                if(blocker==null && stock.online()) displayedCraftBatch=RECIPE_BATCH_SIZE;
                ingredients.add("No ingredients required in Creative");
            } else {
                var inputs=CraftingManager.getInputMaterials(recipe);
                var availability=stock.availability(inputs,blocker==null?RECIPE_BATCH_SIZE:1);
                if(blocker==null) displayedCraftBatch=availability.craftable();
                addMaterials(ingredients,inputs,availability.ingredients());
            }
        }
        if(salvager && recipe!=null) {
            var outputs=CraftingManager.getOutputItemStacks(recipe);
            ingredients.add("To network: "+outputs.stream().map(item->item.getQuantity()+" x "+CatalogView.name(item))
                .collect(java.util.stream.Collectors.joining(", ")));
        }
        String readiness="";
        if(recipe!=null) {
            if(blocker!=null) readiness=blocker;
            else if(!stock.online()) readiness="Network offline";
            else if(displayedCraftBatch==0) readiness=salvager?"Item missing":"Missing crafting ingredients";
            else if(displayedCraftBatch<RECIPE_BATCH_SIZE) readiness="Materials for "+displayedCraftBatch+"/"+RECIPE_BATCH_SIZE+
                (salvager?" salvages":" crafts");
        }
        showReadiness(commands,"#CraftReadiness",readiness);
        label(commands,"#Ingredients",ingredients.toString());

        boolean busy=selectedBench.busy();
        int batchLabel=displayedCraftBatch>=2?displayedCraftBatch:RECIPE_BATCH_SIZE;
        label(commands,"#CraftTen",(salvager?"Salvage x":"Craft x")+batchLabel);
        flag(commands,"#CraftOne.Disabled",busy||displayedCraftBatch==0);
        flag(commands,"#CraftTen.Disabled",busy||displayedCraftBatch<2);
        flag(commands,"#StopCraft.Disabled",!busy);

        flag(commands,"#UpgradeDetails.Visible",hasUpgrade);
        boolean canUpgrade=false;
        if(hasUpgrade) {
            var costs=access.creative()?List.<com.hypixel.hytale.server.core.inventory.MaterialQuantity>of():selectedBench.upgradeMaterials();
            var availability=networkStock.availability(costs,1);
            canUpgrade=availability.craftable()==1;
            label(commands,"#UpgradeTitle","Upgrade to Tier "+(selectedBench.tier()+1));
            showReadiness(commands,"#UpgradeReadiness",!networkStock.online()?"Network offline":
                canUpgrade?"":"Missing ingredients");
            var upgradeIngredients=new StringJoiner("\n");
            addMaterials(upgradeIngredients,costs,availability.ingredients());
            label(commands,"#UpgradeIngredients",access.creative()?"No ingredients required in Creative":
                costs.isEmpty()?"No ingredients required":upgradeIngredients.toString());
        }
        flag(commands,"#UpgradeBench.Disabled",busy||!canUpgrade);
        boolean upgrading=selectedBench.upgrading();
        flag(commands,"#UpgradeProgressRow.Visible",upgrading);
        if(upgrading) {
            int progress=(int)(selectedBench.upgradeProgress()*100);
            String percent=Integer.toString(progress);
            if(!Objects.equals(labels.put("#UpgradeProgress.Value",percent),percent)){
                commands.set("#UpgradeProgress.Value",progress/100f);
            }
            label(commands,"#UpgradePercent",percent+"%");
        }
        label(commands,"#BenchStatus",selectedBench.status);
    }

    private static void addMaterials(StringJoiner text,List<MaterialQuantity> materials,long[] available) {
        for(int i=0;i<materials.size();i++) {
            var material=materials.get(i);
            int required=material.getQuantity();
            text.add(String.format(Locale.US,"%,d/%,d | %s",Math.min(available[i],required),required,CatalogView.materialName(material)));
        }
    }

    private void showReadiness(UICommandBuilder commands,String selector,String text) {
        flag(commands,selector+".Visible",!text.isEmpty());
        label(commands,selector,text);
    }

    private int recipeTabsOffset() {
        return selectedBench!=null && !recipeTabs.isEmpty() && !recipeTabs.getFirst().name().isEmpty()?RECIPE_TABS_HEIGHT:0;
    }

    int recipeContentHeight() {
        int count=mountedRecipeSlots==null?0:mountedRecipeSlots.length;
        int rows=Math.max(CatalogRecipeLayout.VISIBLE_ROWS,Math.ceilDiv(count,CatalogRecipeLayout.COLUMNS));
        return rows*CatalogRecipeLayout.SLOT_PITCH-4;
    }

    private void renderRecipeTabs(UICommandBuilder commands,ItemStack installed) {
        boolean reload=!selectedBench.id.equals(recipeTabStation);
        if(reload) {
            recipeTabStation=selectedBench.id;
            recipeTabs=CatalogRecipeTabs.load(installed,tooltipLanguage());
            selectedRecipeTab=0;
            recipeTabPage=0;
            recipeTabVersion++;
        }
        boolean showTabs=recipeTabsOffset()>0;
        boolean refresh=reload || renderedRecipeTabPage!=recipeTabPage;
        renderedRecipeTabPage=recipeTabPage;
        int lastPage=Math.max(0,Math.ceilDiv(recipeTabs.size(),RECIPE_TABS_PER_PAGE)-1);
        flag(commands,"#RecipeCategoryTabs.Visible",showTabs);
        flag(commands,"#RecipePrevTabPage.Visible",showTabs && lastPage>0);
        flag(commands,"#RecipeNextTabPage.Visible",showTabs && lastPage>0);
        flag(commands,"#RecipePrevTabPage.Disabled",recipeTabPage==0);
        flag(commands,"#RecipeNextTabPage.Disabled",recipeTabPage>=lastPage);
        for(int slot=0;slot<RECIPE_TABS_PER_PAGE;slot++) {
            String tab="#RecipeTab"+slot;
            int index=recipeTabPage*RECIPE_TABS_PER_PAGE+slot;
            boolean present=showTabs && index<recipeTabs.size();
            flag(commands,tab+".Visible",present);
            flag(commands,tab+".Disabled",!present);
            if(present && refresh) {
                var category=recipeTabs.get(index);
                boolean hasIcon=!category.icon().isEmpty();
                commands.set(tab+".TooltipText",category.name());
                if(hasIcon) commands.set(tab+" #Icon.AssetPath",category.icon());
                else label(commands,tab+" #Name",category.name());
                flag(commands,tab+" #Icon.Visible",hasIcon);
                flag(commands,tab+" #Name.Visible",!hasIcon);
            }
            flag(commands,tab+" #Selected.Visible",present && index==selectedRecipeTab);
        }
    }

    private boolean selectRecipeTab(String action) {
        if(recipeTabsOffset()==0) return false;
        int first=recipeTabPage*RECIPE_TABS_PER_PAGE;
        if(action.equals("previous")) {
            if(recipeTabPage==0) return false;
            recipeTabPage--;
            selectedRecipeTab=first-RECIPE_TABS_PER_PAGE;
        } else if(action.equals("next")) {
            int next=first+RECIPE_TABS_PER_PAGE;
            if(next>=recipeTabs.size()) return false;
            recipeTabPage++;
            selectedRecipeTab=next;
        } else {
            if(action.length()!=1 || action.charAt(0)<'0' || action.charAt(0)>'9') return false;
            int index=first+action.charAt(0)-'0';
            if(index>=recipeTabs.size() || index==selectedRecipeTab) return false;
            selectedRecipeTab=index;
        }
        return true;
    }

    void flag(UICommandBuilder commands,String selector,boolean value){String text=Boolean.toString(value);if(!Objects.equals(labels.put(selector,text),text))commands.set(selector,value);}
    void flush(UICommandBuilder commands,UIEventBuilder events) {
        if(events==null)events=new UIEventBuilder();
        for(var binding:pendingBenchBindings)binding.accept(events);pendingBenchBindings.clear();
        sendUpdate(commands,events,false);
    }
    void label(UICommandBuilder commands,String selector,String text) {
        if(!Objects.equals(labels.put(selector,text),text)) commands.set(selector+".Text",text);
    }
    int catalogHeight() {
        return benchWindow!=null && backpack!=null && backpack.getCapacity()>0 ? 700+BENCH_SLOT_PITCH : 700;
    }
    static void setAnchor(UICommandBuilder commands,String selector,Integer width,int height) {
        var anchor=new com.hypixel.hytale.server.core.ui.Anchor();
        if(width!=null) anchor.setWidth(com.hypixel.hytale.server.core.ui.Value.of(width));
        anchor.setHeight(com.hypixel.hytale.server.core.ui.Value.of(height));
        commands.setObject(selector+".Anchor",anchor);
    }
    void fill(UICommandBuilder commands,String selector,int grid,List<StorageNetwork.StoredItem> totals) {
        var snapshot=gestures.displayed(grid);
        if(!archive && grid==CatalogGestures.NETWORK) snapshot=Arrays.copyOf(snapshot,catalog.displaySlotCount(snapshot));
        if(grid==CatalogGestures.BENCHES) snapshot=Arrays.copyOf(snapshot,NetworkBenches.SLOTS);
        if(Arrays.equals(mounted.get(grid),snapshot)) return;
        if(clientStorageScroll() && grid==CatalogGestures.NETWORK) {
            setAnchor(commands,"#StoredCanvas",RECIPE_GRID_WIDTH,snapshot.length/CatalogContainer.COLUMNS*CatalogContainer.SLOT_PITCH-4);
        }
        mounted.put(grid,snapshot);var slots=new ItemGridSlot[snapshot.length];
        var totalsByItem=totals==null?Map.<String,List<StorageNetwork.StoredItem>>of()
            :totals.stream().collect(java.util.stream.Collectors.groupingBy(entry->entry.template.getItemId()));
        for(int i=0;i<snapshot.length;i++) {
            var stack=snapshot[i];
            if(grid==CatalogGestures.BENCHES) flag(commands,"#BenchGhosts["+i+"].Visible",ItemStack.isEmpty(stack));
            var display=new ItemGridSlot();
            if(!ItemStack.isEmpty(stack)) {
                var preview=stack.withMetadata((org.bson.BsonDocument)null);
                if(totals!=null) {
                    long count=totalsByItem.getOrDefault(stack.getItemId(),List.of()).stream()
                        .filter(e->e.template.isStackableWith(stack)).mapToLong(e->e.count).sum();
                    if(count>0) {
                        // The UI shows the total while the native container supplies one stack per transfer.
                        preview=preview.withQuantity((int)Math.min(count,Integer.MAX_VALUE));
                        display.setDescription(String.format(Locale.US,"%,d stored.",count));
                    }
                }
                display.setItemStack(preview);
            }
            display.setActivatable(true);
            slots[i]=display;
        }
        commands.set(selector+".Slots",slots);
    }
    @Override public void handleDataEvent(Ref<EntityStore> ref,Store<EntityStore> store,String raw) {
        if(!active) return; // Hover events already in flight must not update a dismissed page.
        try {
            var data=CatalogInput.parse(raw);
            if(!data.action.equals("search") && !data.action.equals("enter") && !data.action.equals("exit")) {
                var keys=com.google.gson.JsonParser.parseString(raw).getAsJsonObject().keySet().stream().filter(k->k.matches("[A-Za-z0-9@_]{1,40}")).limit(30).toList();
                trace("input action="+data.action+" grid="+data.section+" slot="+data.slot+" from="+data.sourceSection+":"+data.sourceSlot+" quantity="+data.quantity+" shift="+data.shift+" clicks="+data.clickCount+" right="+data.right+" dragRight="+data.dragRight+" active="+active+" token="+session.equals(data.session)+" keys="+keys);
            }
            handleDataEvent(ref,store,data);
        }
        catch(IllegalArgumentException | IllegalStateException ex) {
            if(gestures!=null) gestures.cancel();mounted.clear();notice="Transfer stopped. Please select the item again.";
            var commands=new UICommandBuilder();if(gestures!=null) render(commands);flush(commands,null);
        }
    }
    @Override public void handleDataEvent(Ref<EntityStore> ref,Store<EntityStore> store,CatalogInput data) {
        if(!active) return;
        if(data.section!=null && data.gridVersion!=null && data.gridVersion!=gridVersions.getOrDefault(data.section,0).intValue()) return;
        if(!session.equals(data.session)) {sendUpdate(new UICommandBuilder(),false);return;}
        if(!canAccess(ref)) {close();return;}
        if(data.action.equals("dismiss")) {trace("native dismiss requested");close();return;}
        if(mouseControls!=null && data.action.startsWith("pointer-track-")) {
            int slash=data.action.indexOf('/');
            if(slash<0) return;
            int segment=Integer.parseInt(data.action.substring(slash+1));
            if(segment>=0 && segment<SCROLL_SEGMENTS) {
                mouseControls.trackHover(segment,data.action.startsWith("pointer-track-enter/"));
            }
            return;
        }
        if(!archive && data.action.startsWith("scroll-track/")) {
            if(selectedBench!=null || clientStorageScroll()) return;
            int segment=Integer.parseInt(data.action.substring("scroll-track/".length()));
            if(segment<0 || segment>=SCROLL_SEGMENTS || mouseControls!=null && mouseControls.consumeTrackClick()) return;
            scrollToRow(scrollRail().rowForSegment(segment,SCROLL_SEGMENTS));
            return;
        }
        if(mouseControls!=null && data.section!=null && data.slot!=null) {
            if(data.action.equals("enter")) mouseControls.gridHover(data.section,data.slot,true);
            else if(data.action.equals("exit")) mouseControls.gridHover(data.section,data.slot,false);
        }
        notice="";
        if(!archive && data.action.equals("deposit-all")) {
            gestures.cancel();tooltip.clear();
            var network=StorageNetwork.scan(world,origin);
            var source=backpack==null?inventory:new CombinedItemContainer(inventory,backpack);
            int amount=network.depositAll(source,item->remote==null||remote.canDeposit(item));
            notice=amount>0?String.format(Locale.US,"Deposited %,d items.",amount):"No items deposited.";
            var commands=new UICommandBuilder();render(commands);flush(commands,null);return;
        }
        if(!archive&&(data.action.startsWith("bench/")||data.action.startsWith("recipe-tab/")
            ||Set.of("storage-mode","recipe","craft-one","craft-ten","stop-craft","upgrade-bench").contains(data.action))) {
            gestures.cancel();tooltip.clear();
            if(data.action.startsWith("bench/")) {
                var parts=data.action.split("/");if(parts.length!=5)return;
                var pos=new StorageNetwork.Pos(Integer.parseInt(parts[1]),Integer.parseInt(parts[2]),Integer.parseInt(parts[3]));short slot=Short.parseShort(parts[4]);
                if(slot<0||slot>=NetworkBenches.SLOTS||!StorageNetwork.scan(world,origin).catalogs.contains(pos))return;
                selectedBench=NetworkBenches.station(world,pos,slot);selectedRecipe=null;recipeFingerprint="";
            }else if(data.action.equals("storage-mode")){selectedBench=null;selectedRecipe=null;recipeFingerprint="";}
            else if(data.action.startsWith("recipe-tab/")) {
                if(!selectRecipeTab(data.action.substring("recipe-tab/".length()))) return;
            }
            else if(data.action.equals("recipe")){
                var cell=data.slot==null?null:recipeCell(data.slot);
                if(cell!=null) selectedRecipe=cell.entry();
            }
            else if(selectedBench!=null&&selectedBench.valid()&&StorageNetwork.scan(world,origin).catalogs.contains(selectedBench.pos)) {
                if(data.action.equals("stop-craft"))selectedBench.stop();
                else if(data.action.equals("upgrade-bench")){
                    if(selectedBench.busy()||!selectedBench.hasUpgrade()) notice="Upgrade unavailable.";
                    else if(isCreative(ref)) selectedBench.upgrade(()->isCreative(ref));
                    else selectedBench.upgrade();
                }
                else if(selectedRecipe!=null) {
                    var recipe=selectedRecipe.recipe();
                    var access=recipeAccess(store.getComponent(ref,Player.getComponentType()));
                    var blocker=recipeBlocker(selectedRecipe,access);
                    int count=data.action.equals("craft-ten")?displayedCraftBatch:1;
                    if(blocker!=null) notice=blocker+".";
                    else if(selectedBench.busy()) notice="Bench is busy.";
                    else if(count>0) {
                        var destination=new CombinedItemContainer(inventory,hotbar);
                        boolean free=access.creative()&&!selectedBench.salvager();
                        selectedBench.start(recipe,count,craftIngredients(),destination,()->active&&canAccess(ref)&&(!free||isCreative(ref)),free);
                    }
                }
            }
            var commands=new UICommandBuilder();render(commands);flush(commands,null);return;
        }
        if(data.action.equals("enter") && data.section!=null && data.slot!=null) tooltip.hover(data.section,data.slot);
        else if(data.action.equals("exit") && data.section!=null && data.slot!=null) tooltip.exit(data.section,data.slot);
        else tooltip.clear();
        boolean resetStorageScroll=false;
        if(!archive && (data.action.equals("search") || data.action.equals("quantity") || data.action.equals("alphabetical"))) {
            gestures.cancel();
            mounted.clear();
            var order=data.action.equals("quantity")?CatalogView.Order.QUANTITY:data.action.equals("alphabetical")?CatalogView.Order.ALPHABETICAL:view.order();
            var nextView=new CatalogView(data.search==null?view.search():data.search,order);
            resetStorageScroll=clientStorageScroll() && !view.equals(nextView);
            view=nextView;
            AdvancedStoragePlugin.catalogPreferences.remember(playerRef.getUuid(), view);
            catalog.setView(view);
        } else {
            boolean nativeShiftClick=!archive && data.section!=null && gestures.sections.containsKey(data.section)
                && data.shift && !data.right && !data.dragRight
                && (data.action.equals("pick") || data.action.equals("release"));
            var result=nativeShiftClick || mouseControls!=null && mouseControls.handledShiftClick(data)
                ? CatalogGestures.Result.IGNORED : gestures.handle(data);
            if(!data.action.equals("enter") && !data.action.equals("exit") || result==CatalogGestures.Result.MOVED)
                trace("result="+result+" action="+data.action+" holding="+gestures.holding()+" role="+role);
            // Most hover/press events carry no inventory change. Do not scan the network or send a UI patch.
            if(result==CatalogGestures.Result.IGNORED || result==CatalogGestures.Result.PICKED) {
                var hoverCommands=new UICommandBuilder();tooltip.render(this,hoverCommands);
                if(hoverCommands.getCommands().length>0) sendUpdate(hoverCommands,false);
                return;
            }
            if(result==CatalogGestures.Result.STALE) notice="Items changed. Please select the item again.";
            else if(result==CatalogGestures.Result.REJECTED) notice="Network transfer unavailable. Check inventory and seal capacity.";
        }
        var commands=new UICommandBuilder();
        var events=new UIEventBuilder();
        var reset=gestures.takeResetGrid();
        if(resetStorageScroll) {
            mountClientStorageScroll(commands);
            resetGrid(commands,events,CatalogGestures.NETWORK);
        } else if(reset!=null) resetGrid(commands,events,reset);
        render(commands);flush(commands,events);
    }
    boolean handleQuickMove(Ref<EntityStore> ref,SmartMoveItemStack packet) {
        if(archive || !active || packet.moveType!=SmartMoveType.PutInHotbarOrWindow) return false;
        var grid=gestures.sourceGrid(packet.fromSectionId);
        if(grid==null || gestures.sections.get(grid).nativeId()!=packet.fromSectionId) return false;
        if(!canAccess(ref)) {close();return true;}
        if(!gestures.reserveQuickSweepSlot(grid,packet.fromSlotId)) return true;
        var result=gestures.quickMove(grid,packet.fromSlotId,packet.quantity);
        if(result==CatalogGestures.Result.MOVED) {
            notice="";
            tooltip.clear();
            var commands=new UICommandBuilder();render(commands);flush(commands,null);
        }
        return true;
    }
    boolean beginLocalQuickSweep(int grid,int slot,boolean moveOrigin) {
        var ref=playerRef.getReference();
        if(!active || !canAccess(ref)) return false;
        if(gestures.beginQuickSweep(grid,slot,moveOrigin)==CatalogGestures.Result.MOVED) {
            tooltip.clear();
            var commands=new UICommandBuilder();render(commands);flush(commands,null);
        }
        return gestures.sweeping();
    }
    void endLocalQuickSweep() {
        if(!gestures.endQuickSweep()) return;
        var commands=new UICommandBuilder();render(commands);flush(commands,null);
    }
    void trace(String text) {
        if(traceRemaining-->0) LOGGER.atInfo().log("[AdvancedStorage/Catalog] %s",text);
    }
    void scheduleRefresh() {
        CompletableFuture.delayedExecutor(75,TimeUnit.MILLISECONDS,world).execute(()->{
            if(!active) return;
            var ref=playerRef.getReference();
            if(ref==null || !ref.isValid()) return;
            var player=ref.getStore().getComponent(ref,Player.getComponentType());
            if(player==null || player.getPageManager().getCustomPage()!=this) return;
            if(!canAccess(ref)) {close();return;}
            var commands=new UICommandBuilder();render(commands);
            if(commands.getCommands().length>0) flush(commands,null);
            scheduleRefresh();
        });
    }
    boolean canAccess(Ref<EntityStore> ref) {return remote==null?NativeStorageWindows.canAccess(ref,world,origin,role):remote.valid(ref);}
    @Override protected void close() {
        if(closing || dismissed) return;
        closing=true;active=false;
        stopMouseControls();
        var commands=new UICommandBuilder();tooltip.hide(commands);
        if(gestures!=null) gestures.cancel();
        if(commands.getCommands().length>0)sendUpdate(commands,false);
        super.close();
    }
    @Override public void onDismiss(Ref<EntityStore> ref,Store<EntityStore> store) {
        stopMouseControls();
        tooltip.clear();active=false;if(playerRef!=null) OPEN.remove(playerRef.getUuid(),this);if(gestures!=null) gestures.cancel();
        if(dismissed) return;dismissed=true;
        trace("native dismissed preclean="+closing);
        mounted.clear();labels.clear();
        if(windowClosed!=null) windowClosed.unregister();
        if(playerRef!=null){
            Set<Integer> ids=benchWindow==null?Set.of(window.getId()):Set.of(window.getId(),benchWindow.getId());
            RECENTLY_CLOSED.put(playerRef.getUuid(),ids);
            CompletableFuture.delayedExecutor(5,TimeUnit.SECONDS,world).execute(()->RECENTLY_CLOSED.remove(playerRef.getUuid(),ids));
        }
        var player=store.getComponent(ref,Player.getComponentType());
        if(player!=null && player.getWindowManager().getWindow(window.getId())!=null) player.getWindowManager().closeWindow(ref,window.getId(),store);
        if(player!=null&&benchWindow!=null&&player.getWindowManager().getWindow(benchWindow.getId())!=null)player.getWindowManager().closeWindow(ref,benchWindow.getId(),store);
    }
}
