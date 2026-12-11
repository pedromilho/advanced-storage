package pedro.advancedstorage;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.*;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.component.system.EntityHolderEventSystem;
import com.hypixel.hytale.component.system.tick.EntityTickingSystem;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.modules.block.BlockEntity;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.block.BlockReplaceEvent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockComponentSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import java.util.HashSet;
import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3i;

/** Standalone conduits have an explicit input so a pipe never guesses which chest to empty. */
final class PipeSource implements Component<ChunkStore>,TransferDirections {
    private static ComponentType<ChunkStore,PipeSource> type;
    private static final BuilderCodec<PipeSource> CODEC=BuilderCodec.builder(PipeSource.class,PipeSource::new)
        .append(new KeyedCodec<>("Face",Codec.INTEGER),(pipe,value)->pipe.face=value,pipe->pipe.face).add()
        .append(new KeyedCodec<>("Configured",Codec.BOOLEAN),(pipe,value)->pipe.configured=value,pipe->pipe.configured).add()
        .append(new KeyedCodec<>("SendFaces",Codec.INTEGER),(pipe,value)->pipe.sends=value&63,pipe->pipe.sends).add()
        .append(new KeyedCodec<>("ReceiveFaces",Codec.INTEGER),(pipe,value)->pipe.receives=value&63,pipe->pipe.receives).add()
        .append(new KeyedCodec<>("WhiteList",Codec.STRING_ARRAY),(pipe,value)->pipe.whiteList=ItemTransferSettings.normalize(value),pipe->pipe.whiteList).add()
        .append(new KeyedCodec<>("BlackList",Codec.STRING_ARRAY),(pipe,value)->pipe.blackList=ItemTransferSettings.normalize(value),pipe->pipe.blackList).add()
        .build();

    // Older saves encode the single input face and use automatic outputs until configured.
    private int face=-1;
    private boolean configured;
    private int sends,receives;
    private String[] whiteList=ItemTransferSettings.normalize(null),blackList=ItemTransferSettings.normalize(null);
    private float elapsed;

    static void register(ComponentRegistryProxy<ChunkStore> registry) {
        type=registry.registerComponent(PipeSource.class,"AdvancedStoragePipeSource",CODEC);
        registry.registerSystem(new TransferSystem());
        registry.registerSystem(new ReplaceLive());
        registry.registerSystem(new ReplaceSaved());
        registry.registerSystem(new ConduitConnections.RefreshLoadedConduits());
    }

    @Override public PipeSource clone() {
        var copy=new PipeSource();
        copy.copySettings(this);
        return copy;
    }

    private void copySettings(PipeSource source) {
        face=source.face;configured=source.configured;sends=source.sends;receives=source.receives;
        whiteList=source.whiteList.clone();blackList=source.blackList.clone();
    }

    @Override public String[] filters(boolean deny) {return deny?blackList:whiteList;}

    boolean allows(String id) {
        return TransferDirections.allows(whiteList,blackList,id);
    }

    private int receiveFaces() {return configured?receives:face>=0&&face<6?1<<face:0;}

    @Override public boolean enabled(int direction,boolean receive) {
        return ((receive?receiveFaces():sends)&(1<<direction))!=0;
    }

    boolean routes(int direction,boolean receive,boolean explicit) {
        return configured?enabled(direction,receive):!explicit;
    }

    @Override public void setDirection(int direction,boolean receive,boolean allowed) {
        if(!configured) {receives=receiveFaces();configured=true;face=-1;}
        int bit=1<<direction;
        if(receive) {
            receives=allowed?receives|bit:receives&~bit;
            if(allowed) sends&=~bit;
        } else {
            sends=allowed?sends|bit:sends&~bit;
            if(allowed) receives&=~bit;
        }
    }

    static PipeSource at(World world,StorageNetwork.Pos pos) {return ArchiveItemGate.component(world,pos,type);}

    record Port(String itemId,boolean send,boolean receive) {}

    static Port port(World world,StorageNetwork.Pos pos,int direction) {
        return port(world,pos,direction,false);
    }

    static Port port(World world,StorageNetwork.Pos pos,int direction,boolean gate) {
        var node=StorageNetwork.node(world,pos);
        if(node==null || !node.role().equals(gate?"ItemGate":"Conduit") || (node.ports()&(1<<direction))==0)
            return new Port(null,false,false);
        var neighbor=pos.add(StorageNetwork.DIR[direction]);
        var source=ArchiveItemGate.endpointAt(world,neighbor,true);
        var target=ArchiveItemGate.endpointAt(world,neighbor,false);
        var icon=source!=null?source.pos():target!=null?target.pos():neighbor;
        var block=blockAt(world,icon);
        var adjacent=gate?StorageNetwork.node(world,neighbor):null;
        boolean connectedPipe=adjacent!=null&&adjacent.role().equals("Conduit")
            &&(adjacent.ports()&(1<<StorageNetwork.OPP[direction]))!=0;
        return new Port(block==null||block.getItem()==null?null:block.getItem().getId(),
            target!=null||connectedPipe,source!=null||connectedPipe);
    }

    static boolean canConfigure(World world,StorageNetwork.Pos pos) {
        var node=StorageNetwork.node(world,pos);
        if(node==null||!node.role().equals("Conduit")) return false;
        for(int direction=0;direction<6;direction++) {
            if((node.ports()&(1<<direction))!=0 && sourceAt(world,pos,direction)!=null) return true;
        }
        return false;
    }

    private static BlockType blockAt(World world,StorageNetwork.Pos pos) {
        var chunks=world.getChunkStore();
        var ref=chunks.getChunkSectionReferenceAtBlock(pos.x(),pos.y(),pos.z());
        var section=ref==null||!ref.isValid()?null:chunks.getStore().getComponent(ref,BlockSection.getComponentType());
        if(section==null) return null;
        int id=section.get(pos.x(),pos.y(),pos.z());
        return id==BlockType.EMPTY_ID?null:BlockType.getAssetMap().getAsset(id);
    }

    static PipeSource attach(World world,StorageNetwork.Pos pos) {
        var current=ArchiveItemGate.component(world,pos,type);
        if(current!=null) return current;
        var chunks=world.getChunkStore();
        var store=chunks.getStore();
        var ref=BlockModule.getBlockEntity(world,pos.x(),pos.y(),pos.z());
        var input=new PipeSource();
        if(ref!=null && ref.isValid()) {
            store.addComponent(ref,type,input);
            return input;
        }
        var sectionRef=chunks.getChunkSectionReferenceAtBlock(pos.x(),pos.y(),pos.z());
        if(sectionRef==null || !sectionRef.isValid()) return null;
        var section=store.getComponent(sectionRef,BlockComponentSection.getComponentType());
        var blocks=store.getComponent(sectionRef,BlockSection.getComponentType());
        if(section==null || blocks==null) return null;
        var block=BlockType.getAssetMap().getAsset(blocks.get(pos.x(),pos.y(),pos.z()));
        if(block==null) return null;
        var holder=ChunkStore.REGISTRY.newHolder();
        holder.addComponent(type,input);
        BlockEntity.setBlockEntity(store,sectionRef,section,pos.x(),pos.y(),pos.z(),block,
            blocks.getRotationIndex(pos.x(),pos.y(),pos.z()),holder);
        return input;
    }

    private static ArchiveItemGate.Endpoint sourceAt(World world,StorageNetwork.Pos pos,int face) {
        return ArchiveItemGate.endpointAt(world,pos.add(StorageNetwork.DIR[face]),true);
    }

    private List<ArchiveItemGate.Endpoint> direct(World world,StorageNetwork.Pos pos,int mask,boolean importing) {
        var node=StorageNetwork.node(world,pos);
        if(node==null || !node.role().equals("Conduit")) return List.of();
        var endpoints=new ArrayList<ArchiveItemGate.Endpoint>();
        for(int direction=0;direction<6;direction++) {
            if((node.ports()&mask&(1<<direction))==0) continue;
            var endpoint=ArchiveItemGate.endpointAt(world,pos.add(StorageNetwork.DIR[direction]),importing);
            if(endpoint!=null) endpoints.add(endpoint.filteredBy(this::allows));
        }
        return endpoints;
    }

    boolean transfer(World world,StorageNetwork.Pos pos) {
        var sources=direct(world,pos,receiveFaces(),true);
        if(sources.isEmpty()&&sends==0) return false;
        var network=StorageNetwork.scan(world,pos);
        if(network.active() && configured) {
            boolean received=ArchiveItemGate.receive(network,sources,id->true);
            if(sends==0) return received;
            if(received) network=StorageNetwork.scan(world,pos);
            return ArchiveItemGate.send(network,direct(world,pos,sends,false),id->true)||received;
        }
        if(!network.standalone()||!network.itemGates.isEmpty()||!network.exporters.isEmpty()||sources.isEmpty()) return false;
        var inputs=new HashSet<StorageNetwork.Pos>();
        for(var conduit:network.conduitPositions) {
            var pipe=at(world,conduit);
            if(pipe!=null) for(var source:pipe.direct(world,conduit,pipe.receiveFaces(),true)) inputs.add(source.pos());
        }
        var targets=ArchiveItemGate.endpoints(world,List.of(pos),false,63,configured).stream()
            .filter(endpoint->!inputs.contains(endpoint.pos())).toList();
        return ArchiveItemGate.transferBetween(world,sources,targets,id->true);
    }

    private static void keepInput(PipeSource before,BlockReplaceEvent event) {
        var replacement=event.getNewEntity();
        var after=replacement==null?null:replacement.getComponent(type);
        if(after!=null) after.copySettings(before);
    }

    private static final class ReplaceLive extends EntityEventSystem<ChunkStore,BlockReplaceEvent> {
        ReplaceLive() {super(BlockReplaceEvent.class);}
        @Override public Query<ChunkStore> getQuery() {return type;}
        @Override public void handle(int index,ArchetypeChunk<ChunkStore> chunk,Store<ChunkStore> store,
                                     CommandBuffer<ChunkStore> commands,BlockReplaceEvent event) {
            keepInput(chunk.getComponent(index,type),event);
        }
    }

    private static final class ReplaceSaved extends EntityHolderEventSystem<ChunkStore,BlockReplaceEvent> {
        ReplaceSaved() {super(BlockReplaceEvent.class);}
        @Override public Query<ChunkStore> getQuery() {return type;}
        @Override public void handle(Holder<ChunkStore> holder,Store<ChunkStore> store,
                                     CommandBuffer<ChunkStore> commands,BlockReplaceEvent event) {
            keepInput(holder.getComponent(type),event);
        }
    }

    private static final class TransferSystem extends EntityTickingSystem<ChunkStore> {
        @Override public Query<ChunkStore> getQuery() {return Query.and(type,BlockModule.BlockStateInfo.getComponentType());}

        @Override public void tick(float dt,int index,ArchetypeChunk<ChunkStore> chunk,Store<ChunkStore> store,CommandBuffer<ChunkStore> commands) {
            var pipe=chunk.getComponent(index,type);
            if(pipe.receiveFaces()==0&&pipe.sends==0) return;
            pipe.elapsed+=dt;
            if(pipe.elapsed<1) return;
            pipe.elapsed=0;
            var point=new Vector3i();
            var state=chunk.getComponent(index,BlockModule.BlockStateInfo.getComponentType());
            if(!StorageNetwork.isMainSection(commands,state.getSectionRef())||!state.fillWorldPos(commands,point)) return;
            var world=store.getExternalData().getWorld();
            var pos=new StorageNetwork.Pos(point.x,point.y,point.z);
            try {pipe.transfer(world,pos);}
            catch(RuntimeException ex) {world.getLogger().atWarning().withCause(ex).log("Conduit transfer failed at %s",pos);}
        }
    }
}
