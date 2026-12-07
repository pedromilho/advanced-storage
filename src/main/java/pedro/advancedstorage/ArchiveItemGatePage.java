package pedro.advancedstorage;

import com.google.gson.JsonParser;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.pages.InteractiveCustomUIPage;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

final class ArchiveItemGatePage extends InteractiveCustomUIPage<CatalogInput> {
    private final World world;
    private final StorageNetwork.Pos pos;
    private final ArchiveItemGate gate;
    private final ArcaneItemExporter exporter;
    private final String session=UUID.randomUUID().toString();
    private final TransferFilterControls filters;
    private int channel = 1;
    private List<ArcaneItemExporter.Peer> displayedPeers;
    private boolean pollingPeers;

    ArchiveItemGatePage(PlayerRef player,World world,StorageNetwork.Pos pos,ArchiveItemGate gate) {
        this(player,world,pos,gate,null);
    }

    ArchiveItemGatePage(PlayerRef player,World world,StorageNetwork.Pos pos,ArcaneItemExporter exporter) {
        this(player,world,pos,null,exporter);
    }

    private ArchiveItemGatePage(PlayerRef player,World world,StorageNetwork.Pos pos,ArchiveItemGate gate,ArcaneItemExporter exporter) {
        super(player,CustomPageLifetime.CanDismissOrCloseThroughInteraction,CatalogSettingsPage.CODEC);
        this.world=world;
        this.pos=pos;
        this.gate=gate;
        this.exporter=exporter;
        filters=new TransferFilterControls(session,"#ReceiveGrid","#SendGrid",()->StorageNetwork.dirty(world,pos));
    }

    @Override public void build(Ref<EntityStore> ref,UICommandBuilder commands,UIEventBuilder events,Store<EntityStore> store) {
        commands.append("AdvancedStorage/ArchiveItemGate.ui");
        if(exporter!=null) {
            commands.set("#TransferTitle.Text","ARCANE ITEM EXPORTER");
            CatalogSettingsPage.setAnchor(commands,"#TransferFrame",1092,610);
            commands.set("#ChannelTabs.Visible",true);
            commands.set("#ExporterNameRow.Visible",true);
            commands.set("#ExporterName.Value",exporter.name());
            events.addEventBinding(CustomUIEventBindingType.Activating,"#SaveExporterName",
                EventData.of("Action","rename").append("Session",session)
                    .append("@ExporterName","#ExporterName.Value"),false);
            renderTabs(commands,events);
            pollingPeers=true;
            pollPeers();
        }
        mountControls(ref,store,commands,events);
    }

    private ItemTransferSettings settings() {
        return exporter==null?gate.settings:exporter.channel(channel);
    }

    private void mountControls(Ref<EntityStore> ref,Store<EntityStore> store,UICommandBuilder commands,UIEventBuilder events) {
        commands.clear("#TransferPanel");
        commands.append("#TransferPanel","AdvancedStorage/ItemTransferControls.ui");
        filters.mount(ref,store,commands,events,settings().filters(false),settings().filters(true));
        bindCheckbox(events,"#Receive","receive");
        bindCheckbox(events,"#Send","send");
        bindCheckbox(events,"#SendAll","send-all");
        commands.set("#Receive.Value",settings().receive);
        commands.set("#Send.Value",settings().send);
        commands.set("#SendAll.Value",settings().sendAll);
        if(gate!=null) {
            var network=StorageNetwork.scan(world,pos);
            int face=network.standalone() && network.exporters.isEmpty()?ArchiveItemGate.standaloneInputFace(world,pos):-1;
            if(face>=0) commands.set("#TransferMode.Text","Input: "+List.of("North","East","South","West","Up","Down").get(face));
        }
        if(exporter!=null) {
            CatalogSettingsPage.setAnchor(commands,"#TransferOptions",164,388);
            commands.set("#ExporterPeers.Visible",true);
            displayedPeers=null;
            renderPeers(commands);
        }
    }

    private void renderPeers(UICommandBuilder commands) {
        var peers = new ArrayList<ArcaneItemExporter.Peer>();
        peers.add(exporter.peer(pos));
        peers.addAll(ArcaneItemExporter.peers(world,pos,channel));
        if(peers.equals(displayedPeers)) return;
        displayedPeers = peers;
        commands.clear("#ExporterPeerList");
        for(int i=0;i<peers.size();i++) {
            var peer = peers.get(i);
            var point = peer.position();
            String row = "#ExporterPeerList[" + i + "]";
            commands.append("#ExporterPeerList","AdvancedStorage/ExporterPeerRow.ui");
            commands.set(row + " #PeerName.Text", peer.name());
            commands.set(row + " #PeerCoordinates.Text", "(" + point.x() + ", " + point.y() + ", " + point.z() + ")");
        }
    }

    private void pollPeers() {
        CompletableFuture.delayedExecutor(1,TimeUnit.SECONDS,world).execute(()->{
            if(!pollingPeers) return;
            var ref=playerRef.getReference();
            if(ref==null || !ref.isValid()) return;
            var player=ref.getStore().getComponent(ref,Player.getComponentType());
            if(player==null || player.getPageManager().getCustomPage()!=this) return;
            if(!NativeStorageWindows.canAccess(ref,world,pos,ArcaneItemExporter.ROLE)
                || ArcaneItemExporter.at(world,pos)!=exporter) { close(); return; }
            var commands=new UICommandBuilder();
            renderPeers(commands);
            if(commands.getCommands().length>0) sendUpdate(commands,false);
            pollPeers();
        });
    }

    @Override public void onDismiss(Ref<EntityStore> ref,Store<EntityStore> store) {
        pollingPeers=false;
    }

    private void bindCheckbox(UIEventBuilder events,String selector,String action) {
        var data=EventData.of("Action",action).append("Session",session)
            .append("GridVersion",Integer.toString(filters.version())).append("@Checked",selector+".Value");
        events.addEventBinding(CustomUIEventBindingType.ValueChanged,selector,data,false);
    }

    private void renderTabs(UICommandBuilder commands,UIEventBuilder events) {
        commands.clear("#ChannelTabs");
        for(int number=1;number<=exporter.channelCount();number++) {
            commands.append("#ChannelTabs","AdvancedStorage/ExporterChannelTab.ui");
            String selector="#ChannelTabs["+(number-1)+"] #SelectChannel";
            commands.set(selector+".Text","Channel "+number);
            commands.set(selector+".Disabled",number==channel);
            bindTab(events,selector,"channel/"+number);
        }
        commands.append("#ChannelTabs","AdvancedStorage/ExporterAddChannel.ui");
        commands.set("#AddChannel.Disabled",exporter.channelCount()>=ArcaneItemExporter.MAX_CHANNELS);
        bindTab(events,"#AddChannel","add-channel");
    }

    private void bindTab(UIEventBuilder events,String selector,String action) {
        events.addEventBinding(CustomUIEventBindingType.Activating,selector,
            EventData.of("Action",action).append("Session",session),false);
    }

    private void switchChannel(Ref<EntityStore> ref,Store<EntityStore> store,String action) {
        int selected;
        if(action.equals("add-channel")) {
            selected=exporter.addChannel();
            if(selected==0) return;
            StorageNetwork.dirty(world,pos);
        } else {
            try {selected=Integer.parseInt(action.substring("channel/".length()));}
            catch(NumberFormatException invalid) {return;}
            if(exporter.channel(selected)==null || channel==selected) return;
        }
        channel=selected;
        var commands=new UICommandBuilder();
        var events=new UIEventBuilder();
        renderTabs(commands,events);
        mountControls(ref,store,commands,events);
        sendUpdate(commands,events,false);
    }

    @Override public void handleDataEvent(Ref<EntityStore> ref,Store<EntityStore> store,String raw) {
        if(raw==null || raw.length()>4096) return;
        String role=exporter==null?"ItemGate":ArcaneItemExporter.ROLE;
        if(!NativeStorageWindows.canAccess(ref,world,pos,role)
            || (exporter==null?ArchiveItemGate.at(world,pos)!=gate:ArcaneItemExporter.at(world,pos)!=exporter)) {
            close();
            return;
        }
        CatalogInput input;
        Boolean checked=null;
        try {
            input=CatalogInput.parse(raw);
            if(input.action.equals("receive") || input.action.equals("send") || input.action.equals("send-all")) {
                var value=JsonParser.parseString(raw).getAsJsonObject().get("@Checked");
                if(value!=null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean()) checked=value.getAsBoolean();
                // Custom UI values can also be serialized as strings.
                else if(value!=null && value.isJsonPrimitive()) {
                    if("true".equalsIgnoreCase(value.getAsString())) checked=true;
                    else if("false".equalsIgnoreCase(value.getAsString())) checked=false;
                }
            }
        } catch(RuntimeException invalid) {
            return;
        }
        if(!session.equals(input.session)) return;
        if(exporter!=null && input.action.equals("rename")) {
            var value=JsonParser.parseString(raw).getAsJsonObject().get("@ExporterName");
            if(value==null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) return;
            if(exporter.rename(value.getAsString())) StorageNetwork.dirty(world,pos);
            var commands=new UICommandBuilder();
            commands.set("#ExporterName.Value",exporter.name());
            renderPeers(commands);
            sendUpdate(commands,false);
            return;
        }
        if(exporter!=null && (input.action.equals("add-channel") || input.action.startsWith("channel/"))) {
            switchChannel(ref,store,input.action);
            return;
        }
        if(input.gridVersion==null || input.gridVersion!=filters.version()) return;
        if(checked!=null) {
            var settings=settings();
            switch(input.action) {
                case "receive" -> settings.receive=checked;
                case "send" -> settings.send=checked;
                case "send-all" -> settings.sendAll=checked;
                default -> { return; }
            }
            StorageNetwork.dirty(world,pos);
            return;
        }
        var commands=new UICommandBuilder();
        var events=new UIEventBuilder();
        filters.handle(ref,store,input,commands,events,settings().filters(false),settings().filters(true));
        if(commands.getCommands().length>0) sendUpdate(commands,events,false);
    }
}
