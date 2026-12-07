package pedro.advancedstorage;

import com.google.gson.JsonParser;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.SmartMoveType;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.protocol.packets.inventory.SmartMoveItemStack;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.pages.InteractiveCustomUIPage;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.ui.Value;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

final class ConduitPage extends InteractiveCustomUIPage<CatalogInput> {
    private static final List<String> DIRECTIONS=List.of("Front","Right","Back","Left","Up","Bottom");
    private enum Tab {DIRECTIONS,WHITE,BLACK}
    private record PortState(String itemId,boolean available,boolean checked) {}

    private final World world;
    private final StorageNetwork.Pos pos;
    private final boolean gate;
    private final String session=UUID.randomUUID().toString();
    private final TransferFilterControls filters;
    private List<PortState> mounted=List.of();
    private String[] whiteSlots,blackSlots;
    private Tab tab=Tab.DIRECTIONS;
    private int front;
    private boolean active;

    ConduitPage(PlayerRef player,World world,StorageNetwork.Pos pos) {
        this(player,world,pos,false);
    }

    ConduitPage(PlayerRef player,World world,StorageNetwork.Pos pos,boolean gate) {
        super(player,CustomPageLifetime.CanDismissOrCloseThroughInteraction,CatalogSettingsPage.CODEC);
        this.world=world;
        this.pos=pos;
        this.gate=gate;
        filters=new TransferFilterControls(session,"#WhiteList","#BlackList",()->{
            if(gate) {
                var itemGate=ArchiveItemGate.at(world,pos);
                if(itemGate!=null) itemGate.configureLists(world,pos);
            }
            StorageNetwork.dirty(world,pos);
        });
    }

    private EventData event(String action) {return EventData.of("Action",action).append("Session",session);}

    private static String portSelector(boolean receive,int direction) {
        return "#"+(receive?"Receive":"Send")+DIRECTIONS.get(direction);
    }

    static int frontFrom(StorageNetwork.Pos conduit,double playerX,double playerZ) {
        double dx=conduit.x()+.5-playerX;
        double dz=conduit.z()+.5-playerZ;
        if(Math.abs(dx)>Math.abs(dz)) return dx>0?1:3;
        return dz>0?2:0;
    }

    private int worldFace(int direction) {return direction<4?(front+direction)%4:direction;}

    @Override public void build(Ref<EntityStore> ref,UICommandBuilder commands,UIEventBuilder events,Store<EntityStore> store) {
        var transform=ref==null?null:store.getComponent(ref,TransformComponent.getComponentType());
        if(transform!=null) front=frontFrom(pos,transform.getPosition().x,transform.getPosition().z);
        commands.append("AdvancedStorage/RunicConduit.ui");
        if(gate) commands.set("#DirectionPageTitle.Text","ARCHIVE ITEM GATE");
        for(int direction=0;direction<6;direction++) {
            for(boolean receive:new boolean[]{false,true}) {
                String selector=portSelector(receive,direction)+" #PortCheck";
                events.addEventBinding(CustomUIEventBindingType.ValueChanged,selector,
                    event((receive?"receive/":"send/")+worldFace(direction)).append("@Checked",selector+".Value"),false);
            }
        }
        events.addEventBinding(CustomUIEventBindingType.Activating,"#DirectionsTab",event("directions"),false);
        events.addEventBinding(CustomUIEventBindingType.Activating,"#WhiteListTab",event("white"),false);
        events.addEventBinding(CustomUIEventBindingType.Activating,"#BlackListTab",event("black"),false);
        var pipe=directions();
        if(pipe==null) return;
        paintTab(ref,store,commands,events,pipe);
        active=true;
        if(playerRef!=null) poll();
    }

    @Override public void handleDataEvent(Ref<EntityStore> ref,Store<EntityStore> store,String raw) {
        if(!active) return;
        var pipe=accessible(ref);
        if(pipe==null) {close();return;}
        CatalogInput input;
        try {input=CatalogInput.parse(raw);} catch(RuntimeException invalid) {return;}
        if(!session.equals(input.session)) return;
        var commands=new UICommandBuilder();
        var events=new UIEventBuilder();
        Tab next=switch(input.action) {
            case "directions" -> Tab.DIRECTIONS;
            case "white" -> Tab.WHITE;
            case "black" -> Tab.BLACK;
            default -> null;
        };
        if(next!=null) {
            if(next==tab) return;
            tab=next;
            paintTab(ref,store,commands,events,pipe);
        } else if(tab==Tab.DIRECTIONS) {
            updateDirection(commands,pipe,input,raw);
        } else {
            if(input.section!=null && (tab==Tab.WHITE&&input.section==TransferFilterControls.SECOND_GRID
                ||tab==Tab.BLACK&&input.section==TransferFilterControls.FIRST_GRID)) return;
            filters.handle(ref,store,input,commands,events,pipe.filters(false),pipe.filters(true),activeFilter());
            if(!Arrays.equals(whiteSlots,pipe.filters(false))||!Arrays.equals(blackSlots,pipe.filters(true))) rememberFilters(pipe);
        }
        if(commands.getCommands().length>0) sendUpdate(commands,events,false);
    }

    private int activeFilter() {
        return tab==Tab.WHITE?TransferFilterControls.FIRST_GRID:TransferFilterControls.SECOND_GRID;
    }

    boolean handleQuickMove(Ref<EntityStore> ref,SmartMoveItemStack packet) {
        if(!active||tab==Tab.DIRECTIONS||packet.moveType!=SmartMoveType.PutInHotbarOrWindow) return false;
        var pipe=accessible(ref);
        if(pipe==null) {close();return true;}
        var commands=new UICommandBuilder();
        boolean handled=filters.quickMove(ref,ref.getStore(),commands,pipe.filters(false),pipe.filters(true),
            activeFilter(),packet.fromSectionId,packet.fromSlotId);
        if(commands.getCommands().length>0) {
            rememberFilters(pipe);
            sendUpdate(commands,false);
        }
        return handled;
    }

    private void updateDirection(UICommandBuilder commands,TransferDirections pipe,CatalogInput input,String raw) {
        boolean receive=input.action.startsWith("receive/");
        if(!receive&&!input.action.startsWith("send/")) return;
        int direction;
        Boolean checked;
        try {
            direction=Integer.parseInt(input.action.substring(input.action.indexOf('/')+1));
            var value=JsonParser.parseString(raw).getAsJsonObject().get("@Checked");
            if(value==null||!value.isJsonPrimitive()) return;
            checked=switch(value.getAsString().toLowerCase(Locale.ROOT)) {case "true" -> true;case "false" -> false;default -> null;};
        } catch(RuntimeException invalid) {return;}
        if(direction<0||direction>=6||checked==null) return;
        var port=PipeSource.port(world,pos,direction,gate);
        if(receive?port.receive():port.send()) {
            if(pipe instanceof ArchiveItemGate itemGate) itemGate.configureDirections(world,pos);
            pipe.setDirection(direction,receive,checked);
            StorageNetwork.dirty(world,pos);
        } else mounted=List.of();
        paintDirections(commands,pipe);
    }

    private TransferDirections directions() {return gate?ArchiveItemGate.at(world,pos):PipeSource.at(world,pos);}

    private TransferDirections accessible(Ref<EntityStore> ref) {
        if(!NativeStorageWindows.canAccess(ref,world,pos,gate?"ItemGate":"Conduit")||(!gate&&!PipeSource.canConfigure(world,pos))) return null;
        return directions();
    }

    private void paintTab(Ref<EntityStore> ref,Store<EntityStore> store,UICommandBuilder commands,UIEventBuilder events,TransferDirections pipe) {
        boolean directions=tab==Tab.DIRECTIONS;
        commands.set("#DirectionsTab.Disabled",directions);
        commands.set("#WhiteListTab.Disabled",tab==Tab.WHITE);
        commands.set("#BlackListTab.Disabled",tab==Tab.BLACK);
        commands.set("#Directions.Visible",directions);
        commands.set("#FilterHost.Visible",!directions);
        commands.clear("#FilterHost");
        if(directions) {
            paintDirections(commands,pipe);
        } else {
            commands.append("#FilterHost","AdvancedStorage/RunicConduitFilters.ui");
            commands.set("#WhiteListGroup.Visible",tab==Tab.WHITE);
            commands.set("#BlackListGroup.Visible",tab==Tab.BLACK);
            filters.mount(ref,store,commands,events,pipe.filters(false),pipe.filters(true));
            rememberFilters(pipe);
        }
    }

    private void paintDirections(UICommandBuilder commands,TransferDirections pipe) {
        var states=new ArrayList<PortState>();
        var gateFaces=pipe instanceof ArchiveItemGate itemGate?itemGate.faces(world,pos):null;
        for(int direction=0;direction<6;direction++) {
            int face=worldFace(direction);
            var port=PipeSource.port(world,pos,face,gate);
            for(boolean receive:new boolean[]{false,true}) {
                boolean available=receive?port.receive():port.send();
                boolean checked=gateFaces==null?pipe.enabled(face,receive):((receive?gateFaces.receive():gateFaces.send())&(1<<face))!=0;
                var state=new PortState(port.itemId(),available,checked);
                int index=states.size();
                states.add(state);
                PortState previous=index<mounted.size()?mounted.get(index):null;
                if(state.equals(previous)) continue;
                String selector=portSelector(receive,direction);
                if(previous==null||!Objects.equals(previous.itemId(),state.itemId())) paintPreview(commands,selector,state.itemId());
                commands.set(selector+" #PortCheck.Value",available&&state.checked());
                commands.set(selector+" #PortCheck.HitTestVisible",available);
            }
        }
        mounted=List.copyOf(states);
    }

    private void paintPreview(UICommandBuilder commands,String selector,String itemId) {
        String preview=selector+" #PortPreview";
        commands.set(preview+".Visible",itemId!=null);
        if(itemId==null) return;
        var stack=new ItemStack(itemId,1);
        var tooltip=StorageTooltip.content(stack,playerRef==null?"en-US":playerRef.getLanguage(),null);
        commands.set(preview+" #PortIcon.ItemId",itemId);
        commands.set(preview+".TextTooltipStyle",Value.ref(StorageTooltip.UI_DOCUMENT,"ItemTooltip"+tooltip.skin()));
        commands.set(preview+".TooltipTextSpans",StorageTooltip.itemText(stack,tooltip));
    }

    private void rememberFilters(TransferDirections pipe) {
        whiteSlots=pipe.filters(false).clone();
        blackSlots=pipe.filters(true).clone();
    }

    private void poll() {
        CompletableFuture.delayedExecutor(1,TimeUnit.SECONDS,world).execute(()->{
            if(!active) return;
            var ref=playerRef.getReference();
            if(ref==null||!ref.isValid()) return;
            var player=ref.getStore().getComponent(ref,Player.getComponentType());
            if(player==null||player.getPageManager().getCustomPage()!=this) return;
            var pipe=accessible(ref);
            if(pipe==null) {close();return;}
            var commands=new UICommandBuilder();
            if(tab==Tab.DIRECTIONS) paintDirections(commands,pipe);
            else if(!Arrays.equals(whiteSlots,pipe.filters(false))||!Arrays.equals(blackSlots,pipe.filters(true))) {
                filters.refresh(commands,pipe.filters(false),pipe.filters(true));
                rememberFilters(pipe);
            }
            if(commands.getCommands().length>0) sendUpdate(commands,false);
            poll();
        });
    }

    @Override public void onDismiss(Ref<EntityStore> ref,Store<EntityStore> store) {active=false;}
}
