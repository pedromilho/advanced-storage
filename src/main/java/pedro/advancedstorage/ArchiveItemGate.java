package pedro.advancedstorage;

import com.hypixel.hytale.builtin.crafting.component.ProcessingBenchBlock;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentRegistryProxy;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.tick.EntityTickingSystem;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.protocol.BlockPosition;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.CombinedItemContainer;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockComponentSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import org.joml.Vector3i;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/** Settings live on the block entity. Filter entries are item IDs, never stacks. */
public final class ArchiveItemGate implements Component<ChunkStore>,TransferDirections {
    static final String ITEM_ID="AdvancedStorage_Archive_Item_Gate";
    private static final String TRANSFER_ENDPOINT_TAG = "AdvancedStorageTransferEndpoint";
    private static final Map<String, String[]> TRANSFER_ENDPOINT_TAGS = Map.of(TRANSFER_ENDPOINT_TAG, new String[0]);
    private static ComponentType<ChunkStore,ArchiveItemGate> type;
    static final BuilderCodec<ArchiveItemGate> CODEC=BuilderCodec.builder(ArchiveItemGate.class,ArchiveItemGate::new)
        .append(new KeyedCodec<>("Receive",Codec.BOOLEAN),(gate,value)->gate.settings.receive=value,gate->gate.settings.receive).add()
        .append(new KeyedCodec<>("Send",Codec.BOOLEAN),(gate,value)->gate.settings.send=value,gate->gate.settings.send).add()
        .append(new KeyedCodec<>("SendAll",Codec.BOOLEAN),(gate,value)->gate.settings.sendAll=value,gate->gate.settings.sendAll).add()
        .append(new KeyedCodec<>("ReceiveFilters",Codec.STRING_ARRAY),(gate,value)->gate.settings.setFilters(false,value),gate->gate.settings.filters(false)).add()
        .append(new KeyedCodec<>("SendFilters",Codec.STRING_ARRAY),(gate,value)->gate.settings.setFilters(true,value),gate->gate.settings.filters(true)).add()
        .append(new KeyedCodec<>("DirectionsConfigured",Codec.BOOLEAN),(gate,value)->gate.directionsConfigured=value,gate->gate.directionsConfigured).add()
        .append(new KeyedCodec<>("SendFaces",Codec.INTEGER),(gate,value)->gate.sendFaces=value&63,gate->gate.sendFaces).add()
        .append(new KeyedCodec<>("ReceiveFaces",Codec.INTEGER),(gate,value)->gate.receiveFaces=value&63,gate->gate.receiveFaces).add()
        .append(new KeyedCodec<>("ListsConfigured",Codec.BOOLEAN),(gate,value)->gate.listsConfigured=value,gate->gate.listsConfigured).add()
        .append(new KeyedCodec<>("WhiteList",Codec.STRING_ARRAY),(gate,value)->gate.whiteList=ItemTransferSettings.normalize(value),gate->gate.whiteList).add()
        .append(new KeyedCodec<>("BlackList",Codec.STRING_ARRAY),(gate,value)->gate.blackList=ItemTransferSettings.normalize(value),gate->gate.blackList).add()
        .build();

    ItemTransferSettings settings=new ItemTransferSettings();
    private boolean directionsConfigured,listsConfigured;
    private int sendFaces,receiveFaces;
    private String[] whiteList=ItemTransferSettings.normalize(null),blackList=ItemTransferSettings.normalize(null);
    private float transferTimer;

    static void register(ComponentRegistryProxy<ChunkStore> registry) {
        type=registry.registerComponent(ArchiveItemGate.class,"AdvancedStorageItemGate",CODEC);
        registry.registerSystem(new TransferSystem());
    }

    static void tagTransferEndpoint(BlockType block) {
        var data = block.getData();
        if (data == null || data.getRawTags().containsKey("AdvancedStorageRole")
            || data.getRawTags().containsKey(TRANSFER_ENDPOINT_TAG)) return;
        var components = block.getBlockEntity();
        if (components != null && (components.getComponent(ItemContainerBlock.getComponentType()) != null
            || components.getComponent(ProcessingBenchBlock.getComponentType()) != null)) {
            data.putTags(TRANSFER_ENDPOINT_TAGS);
        }
    }

    static boolean isTaggedEndpoint(BlockType block) {
        return block != null && block.getData() != null && block.getData().getRawTags().containsKey(TRANSFER_ENDPOINT_TAG);
    }

    static ArchiveItemGate at(World world,StorageNetwork.Pos pos) {
        return component(world,pos,type);
    }

    static <T extends Component<ChunkStore>> T component(World world,StorageNetwork.Pos pos,ComponentType<ChunkStore,T> componentType) {
        var chunks=world.getChunkStore();
        var store=chunks.getStore();
        var ref=BlockModule.getBlockEntity(world,pos.x(),pos.y(),pos.z());
        if(ref!=null && ref.isValid()) return store.getComponent(ref,componentType);
        var sectionRef=chunks.getChunkSectionReferenceAtBlock(pos.x(),pos.y(),pos.z());
        if(sectionRef==null || !sectionRef.isValid()) return null;
        var section=store.getComponent(sectionRef,BlockComponentSection.getComponentType());
        var holder=section==null?null:section.getBlockHolder(ChunkUtil.indexBlock(pos.x(),pos.y(),pos.z()));
        return holder==null?null:holder.getComponent(componentType);
    }

    @Override public ArchiveItemGate clone() {
        var clone=new ArchiveItemGate();
        clone.settings=settings.copy();
        clone.directionsConfigured=directionsConfigured;
        clone.listsConfigured=listsConfigured;
        clone.sendFaces=sendFaces;
        clone.receiveFaces=receiveFaces;
        clone.whiteList=whiteList.clone();
        clone.blackList=blackList.clone();
        return clone;
    }

    @Override public String[] filters(boolean deny) {return deny?blackList:whiteList;}

    void configureLists(World world,StorageNetwork.Pos pos) {
        configureDirections(world,pos);
        listsConfigured=true;
    }

    record Faces(int send,int receive) {}

    Faces faces(World world,StorageNetwork.Pos pos) {
        if(directionsConfigured) return new Faces(sendFaces,receiveFaces);
        var network=StorageNetwork.scan(world,pos);
        if(network.standalone()&&network.exporters.isEmpty()) {
            if(!settings.receive&&!settings.canSend()) return new Faces(0,0);
            int input=standaloneInputFace(world,pos);
            if(input<0) return new Faces(0,0);
            int mask=1<<input;
            return new Faces(63^mask,mask);
        }
        return new Faces(settings.canSend()?63:0,settings.receive?63:0);
    }

    void configureDirections(World world,StorageNetwork.Pos pos) {
        if(directionsConfigured) return;
        var faces=faces(world,pos);
        sendFaces=faces.send();
        receiveFaces=faces.receive();
        directionsConfigured=true;
    }

    @Override public boolean enabled(int direction,boolean receive) {
        return ((receive?receiveFaces:sendFaces)&(1<<direction))!=0;
    }

    @Override public void setDirection(int direction,boolean receive,boolean allowed) {
        int bit=1<<direction;
        if(receive) {
            receiveFaces=allowed?receiveFaces|bit:receiveFaces&~bit;
            if(allowed) sendFaces&=~bit;
        } else {
            sendFaces=allowed?sendFaces|bit:sendFaces&~bit;
            if(allowed) receiveFaces&=~bit;
        }
    }

    record Endpoint(StorageNetwork.Pos pos,ItemContainer inventory,Predicate<String> filter) {
        Endpoint(StorageNetwork.Pos pos,ItemContainer inventory) {this(pos,inventory,id->true);}
        boolean allows(String id) {return filter.test(id);}
        Endpoint filteredBy(Predicate<String> additional) {return new Endpoint(pos,inventory,filter.and(additional));}
    }

    void transfer(World world,StorageNetwork.Pos origin) {
        var network=StorageNetwork.scan(world,origin);
        if(directionsConfigured) {
            var sources=endpoints(world,List.of(origin),true,receiveFaces);
            var targets=endpoints(world,List.of(origin),false,sendFaces);
            if(network.active()) {
                boolean received=receive(network,sources,id->allows(id,true));
                if(received) network=StorageNetwork.scan(world,origin);
                var inputs=new HashSet<StorageNetwork.Pos>();
                for(var source:sources) inputs.add(source.pos());
                send(network,targets.stream().filter(target->!inputs.contains(target.pos())).toList(),id->allows(id,false));
            } else if(network.standalone()&&network.exporters.isEmpty()) {
                transferBetween(world,sources,targets,id->allows(id,true)&&allows(id,false));
            }
            return;
        }
        if(network.active()) {
            if(settings.receive) receive(network,endpoints(world,List.of(origin),true),settings::receives);
            if(settings.canSend()) send(StorageNetwork.scan(world,origin),endpoints(world,List.of(origin),false),settings::sends);
        } else if(network.standalone() && network.exporters.isEmpty()) {
            int input=standaloneInputFace(world,origin);
            if(input<0) return;
            int sourceFace=1<<input;
            var sources=endpoints(world,List.of(origin),true,sourceFace);
            var destinations=endpoints(world,List.of(origin),false,63^sourceFace);
            transferBetween(world,sources,destinations,id->settings.sends(id)||settings.receives(id));
        }
    }

    private boolean allows(String id,boolean receive) {
        if(listsConfigured) return TransferDirections.allows(whiteList,blackList,id);
        var filters=settings.filters(!receive);
        return (!receive&&settings.sendAll)||!ItemTransferSettings.hasFilter(filters)||ItemTransferSettings.matches(filters,id);
    }

    static int standaloneInputFace(World world,StorageNetwork.Pos pos) {
        var chunks=world.getChunkStore();
        var ref=chunks.getChunkSectionReferenceAtBlock(pos.x(),pos.y(),pos.z());
        var section=ref==null||!ref.isValid()?null:chunks.getStore().getComponent(ref,BlockSection.getComponentType());
        if(section==null) return -1;
        var back=new Vector3i(StorageNetwork.DIR[0]);
        RotationTuple.get(section.getRotationIndex(pos.x(),pos.y(),pos.z())).applyRotationTo(back);
        for(int face=0;face<StorageNetwork.DIR.length;face++) if(back.equals(StorageNetwork.DIR[face])) return face;
        return -1;
    }

    static List<Endpoint> endpoints(World world, List<StorageNetwork.Pos> origins, boolean importing) {
        return endpoints(world,origins,importing,63);
    }

    static List<Endpoint> endpoints(World world,List<StorageNetwork.Pos> origins,boolean importing,int originFaces) {
        return endpoints(world,origins,importing,originFaces,false);
    }

    static List<Endpoint> endpoints(World world,List<StorageNetwork.Pos> origins,boolean importing,int originFaces,boolean explicit) {
        var endpoints = new LinkedHashMap<StorageNetwork.Pos,Endpoint>();
        var pending = new ArrayDeque<>(origins);
        var roots = new HashSet<>(origins);
        var visited = new HashSet<>(origins);
        while (!pending.isEmpty()) {
            var pos = pending.remove();
            var node = StorageNetwork.node(world, pos);
            if (node == null) continue;
            var pipe="Conduit".equals(node.role())?PipeSource.at(world,pos):null;
            int ports=roots.contains(pos)?node.ports()&originFaces:node.ports();
            for (int face = 0; face < StorageNetwork.DIR.length; face++) {
                if((ports & (1 << face))==0) continue;
                var neighbor = pos.add(StorageNetwork.DIR[face]);
                var next = StorageNetwork.node(world, neighbor);
                if (next == null) {
                    if(pipe==null?explicit:!pipe.routes(face,importing,explicit)) continue;
                    var endpoint=endpointAt(world,neighbor,importing);
                    if(endpoint==null) continue;
                    if(pipe!=null) endpoint=endpoint.filteredBy(pipe::allows);
                    endpoints.merge(endpoint.pos(),endpoint,(first,second)->
                        new Endpoint(first.pos(),first.inventory(),first.filter().or(second.filter())));
                } else if ("Conduit".equals(next.role()) && (next.ports() & (1 << StorageNetwork.OPP[face])) != 0
                    && !visited.contains(neighbor)) {
                    if(visited.size()>=StorageNetwork.MAX_NODES) return List.of();
                    visited.add(neighbor);
                    pending.add(neighbor);
                }
            }
        }
        return List.copyOf(endpoints.values());
    }

    static Endpoint endpointAt(World world,StorageNetwork.Pos neighbor,boolean importing) {
        var chunks = world.getChunkStore();
        var section = chunks.getChunkSectionReferenceAtBlock(neighbor.x(), neighbor.y(), neighbor.z());
        if (section == null || !section.isValid()) return null;
        var blocks = chunks.getStore().getComponent(section, BlockSection.getComponentType());
        if (blocks == null || blocks.get(neighbor.x(), neighbor.y(), neighbor.z()) == BlockType.EMPTY_ID) return null;
        var base = BlockOperations.resolveBaseBlockPosition(chunks, new BlockPosition(neighbor.x(), neighbor.y(), neighbor.z()));
        var pos = new StorageNetwork.Pos(base.x, base.y, base.z);
        if (StorageNetwork.node(world,pos)!=null) return null;

        var bench = component(world,pos,ProcessingBenchBlock.getComponentType());
        if(bench!=null) {
            if(importing) return bench.getOutputContainer()==null?null:new Endpoint(pos,bench.getOutputContainer());
            var input=bench.getInputContainer();
            var fuel=bench.getFuelContainer();
            if(input==null) return fuel==null?null:new Endpoint(pos,fuel);
            return new Endpoint(pos,fuel==null?input:new CombinedItemContainer(input,fuel));
        }
        var storage = component(world, pos, ItemContainerBlock.getComponentType());
        return storage==null||storage.getItemContainer()==null?null:new Endpoint(pos,storage.getItemContainer());
    }

    static boolean receive(StorageNetwork network,List<Endpoint> endpoints,Predicate<String> accepts) {
        for(var endpoint:endpoints) for(short slot=0;slot<endpoint.inventory.getCapacity();slot++) {
            var item=endpoint.inventory.getItemStack(slot);
            if(ItemStack.isEmpty(item) || SealData.capacity(item)>0) continue;
            if(!accepts.test(item.getItemId()) || !endpoint.allows(item.getItemId())) continue;
            if(network.deposit(endpoint.inventory,slot)==0) return false;
            StorageNetwork.dirty(network.world,endpoint.pos);
            return true;
        }
        return false;
    }

    static boolean send(StorageNetwork network,List<Endpoint> endpoints,Predicate<String> accepts) {
        if(!network.active()) return false;
        for(var entry:network.contents()) {
            if(!accepts.test(entry.template.getItemId())) continue;
            int amount=(int)Math.min(entry.count,entry.template.getItem().getMaxStack());
            for(var endpoint:endpoints) {
                if(!endpoint.allows(entry.template.getItemId())) continue;
                if(network.withdraw(endpoint.inventory,entry.template,amount)>0
                    || (amount>1 && network.withdraw(endpoint.inventory,entry.template,1)>0)) {
                    StorageNetwork.dirty(network.world,endpoint.pos);
                    return true;
                }
            }
        }
        return false;
    }

    static boolean transferBetween(World world,List<Endpoint> sources,List<Endpoint> targets,java.util.function.Predicate<String> allows) {
        if(targets.isEmpty()) return false;
        var sourcePositions=new HashSet<StorageNetwork.Pos>();
        for(var source:sources) sourcePositions.add(source.pos());
        for(var source:sources) for(short slot=0;slot<source.inventory().getCapacity();slot++) {
            var item=source.inventory().getItemStack(slot);
            if(ItemStack.isEmpty(item)||SealData.capacity(item)>0||!allows.test(item.getItemId())) continue;
            for(var target:targets) {
                if(sourcePositions.contains(target.pos())||source.inventory()==target.inventory()
                    ||!source.allows(item.getItemId())||!target.allows(item.getItemId())) continue;
                int count=Math.min(item.getQuantity(),Math.max(1,item.getItem().getMaxStack()));
                if(source.inventory().moveItemStackFromSlot(slot,count,target.inventory(),false,true).succeeded()) {
                    StorageNetwork.dirty(world,source.pos());StorageNetwork.dirty(world,target.pos());
                    return true;
                }
            }
        }
        return false;
    }

    private static final class TransferSystem extends EntityTickingSystem<ChunkStore> {
        @Override public Query<ChunkStore> getQuery() {
            return Query.and(type,BlockModule.BlockStateInfo.getComponentType());
        }

        @Override public void tick(float dt,int index,ArchetypeChunk<ChunkStore> chunk,Store<ChunkStore> store,CommandBuffer<ChunkStore> commands) {
            var gate=chunk.getComponent(index,type);
            if(gate.directionsConfigured?(gate.receiveFaces|gate.sendFaces)==0:!gate.settings.receive&&!gate.settings.send) return;
            gate.transferTimer+=dt;
            if(gate.transferTimer<1) return;
            gate.transferTimer=0;
            var point=new Vector3i();
            var state=chunk.getComponent(index,BlockModule.BlockStateInfo.getComponentType());
            if(!StorageNetwork.isMainSection(commands,state.getSectionRef())||!state.fillWorldPos(commands,point)) return;
            var world=store.getExternalData().getWorld();
            var pos=new StorageNetwork.Pos(point.x,point.y,point.z);
            var node=StorageNetwork.node(world,pos);
            if(node==null || !node.role().equals("ItemGate")) return;
            try {
                gate.transfer(world,pos);
            } catch(RuntimeException error) {
                world.getLogger().atWarning().withCause(error).log("Archive Item Gate transfer failed at %s",pos);
            }
        }
    }
}
