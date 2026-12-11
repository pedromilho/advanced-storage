package pedro.advancedstorage;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.protocol.BlockPosition;
import com.hypixel.hytale.protocol.BlockTypeConnectedBlockShape;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.ChunkSection;
import com.hypixel.hytale.server.core.universe.world.connectedblocks.ConnectedBlocksUtil.ConnectedBlockResult;
import com.hypixel.hytale.server.core.universe.world.connectedblocks.config.PatternedConnectedBlockRuleSet;
import com.hypixel.hytale.server.core.universe.world.connectedblocks.config.rule.ConnectedBlockContext;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkGrid;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import org.joml.Vector3i;
import org.joml.Vector3ic;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/** Includes occupied cells of multiblock inventories in the existing conduit patterns. */
public final class ConduitConnections extends PatternedConnectedBlockRuleSet {
    private static final String CONDUIT="AdvancedStorage_Runic_Conduit";
    private static final String ENDPOINT="Endpoint";
    static final BuilderCodec<ConduitConnections> CODEC =
        BuilderCodec.builder(ConduitConnections.class, ConduitConnections::new, PatternedConnectedBlockRuleSet.CODEC).build();

    @Override
    public Optional<ConnectedBlockResult> getConnectedBlockType(ChunkGrid grid, Vector3ic position, BlockType block,
            int rotation, Vector3ic affected, boolean placement) {
        // The native shape table indexes the original blocks, including when the placed block is in its Endpoint state.
        var base=BlockType.getAssetMap().getAsset(shapeId(block));
        if(base==null) return Optional.empty();
        var shape=desiredShape(grid,position,base,rotation,affected,placement);
        return grid.isMainChunkGrid()?shape.map(result->endpointResult(grid,position,result)):shape;
    }

    private Optional<ConnectedBlockResult> desiredShape(ChunkGrid grid,Vector3ic position,BlockType block,
            int rotation,Vector3ic affected,boolean placement) {
        var fillers = new HashMap<Vector3i, BlockType>();
        for (var direction : StorageNetwork.DIR) {
            var neighbor = new Vector3i(position).add(direction);
            var section = sectionAt(grid, neighbor.x, neighbor.y, neighbor.z);
            if (section == null || section.getFiller(neighbor.x, neighbor.y, neighbor.z) == 0) continue;
            var base = BlockOperations.resolveBaseBlockPosition(grid, new BlockPosition(neighbor.x, neighbor.y, neighbor.z));
            var baseSection = sectionAt(grid, base.x, base.y, base.z);
            if (baseSection == null) continue;
            var endpoint = BlockType.getAssetMap().getAsset(baseSection.get(base.x, base.y, base.z));
            if (ArchiveItemGate.isTaggedEndpoint(endpoint)) fillers.put(direction, endpoint);
        }
        if (fillers.isEmpty()) return super.getConnectedBlockType(grid, position, block, rotation, affected, placement);

        var rules = getRuleSetAsset();
        if (rules == null || rules.getPatterns() == null) return Optional.empty();
        var context = new EndpointContext(grid, this, position, fillers);
        context.buildQuickAccessRegion();
        var original = RotationTuple.get(rotation);
        for (var pattern : rules.getPatterns()) {
            if (pattern.getOutput() == null) continue;
            var shape = rules.getShapes().get(pattern.getOutput().getShapeId());
            if (shape == null || !(shape.toPacket() instanceof BlockTypeConnectedBlockShape output)) continue;
            var result = BlockType.getAssetMap().getAsset(output.blockId);
            if (result == null) continue;
            var rule = pattern.getRule();
            if (rule == null) return result(result, original, shape.getRelativeRotation());
            for (var allowed : pattern.getAllowedTransformRotations()) {
                var transformed = pattern.isTransformRulesWithOrientation() ? RotationTuple.compose(original, allowed) : allowed;
                context.setRotation(transformed);
                if (rule.check(context)) return result(result, transformed, shape.getRelativeRotation());
            }
        }
        return Optional.empty();
    }

    static String shapeId(BlockType block) {
        if(block==null) return null;
        String base=block.getDefaultStateKey();
        if(base!=null&&base.startsWith(CONDUIT)) return base;
        String id=block.getId();
        return id.startsWith(CONDUIT)?id:null;
    }

    private static ConnectedBlockResult endpointResult(ChunkGrid grid,Vector3ic pos,ConnectedBlockResult result) {
        var assets=BlockType.getAssetMap();
        var block=assets.getAsset(result.blockTypeKey());
        String shape=shapeId(block);
        if(shape==null||!hasEndpoint(grid,pos.x(),pos.y(),pos.z(),StorageNetwork.conduitPorts(shape,result.rotationIndex())))
            return result;
        var variant=block.getBlockForState(ENDPOINT);
        if(variant==null) return result;
        var endpoint=new ConnectedBlockResult(variant.getId(),result.rotationIndex());
        result.getAdditionalConnectedBlocks().forEach((offset,added)->endpoint.addAdditionalBlock(offset,added.left(),added.rightInt()));
        return endpoint;
    }

    private static boolean hasEndpoint(ChunkGrid grid,int x,int y,int z,int ports) {
        for(int face=0;face<StorageNetwork.DIR.length;face++) {
            if((ports&(1<<face))==0) continue;
            var direction=StorageNetwork.DIR[face];
            int nx=x+direction.x,ny=y+direction.y,nz=z+direction.z;
            var section=sectionAt(grid,nx,ny,nz);
            if(section==null) continue;
            int id=section.get(nx,ny,nz);
            if(id==BlockType.EMPTY_ID) continue;
            if(section.getFiller(nx,ny,nz)!=0) {
                var base=BlockOperations.resolveBaseBlockPosition(grid,new BlockPosition(nx,ny,nz));
                section=sectionAt(grid,base.x,base.y,base.z);
                if(section==null) continue;
                id=section.get(base.x,base.y,base.z);
            }
            if(ArchiveItemGate.isTaggedEndpoint(BlockType.getAssetMap().getAsset(id))) return true;
        }
        return false;
    }

    /** Refresh the interaction state of conduits already placed in a saved world. */
    static final class RefreshLoadedConduits extends RefSystem<ChunkStore> {
        @Override public Query<ChunkStore> getQuery() {
            return Query.and(ChunkSection.getComponentType(),BlockSection.getComponentType());
        }

        @Override public void onEntityAdded(Ref<ChunkStore> ref,AddReason reason,Store<ChunkStore> store,CommandBuffer<ChunkStore> commands) {
            var chunks=store.getExternalData();
            chunks.getWorld().execute(()->refresh(chunks,ref));
        }

        @Override public void onEntityRemove(Ref<ChunkStore> ref,RemoveReason reason,Store<ChunkStore> store,CommandBuffer<ChunkStore> commands) {}

        private static void refresh(ChunkStore chunks,Ref<ChunkStore> ref) {
            var store=chunks.getStore();
            if(!StorageNetwork.isMainSection(store,ref)) return;
            var section=store.getComponent(ref,ChunkSection.getComponentType());
            var blocks=store.getComponent(ref,BlockSection.getComponentType());
            if(section==null||blocks==null) return;
            var assets=BlockType.getAssetMap();
            var conduitIds=new it.unimi.dsi.fastutil.ints.IntOpenHashSet();
            boolean[] endpoint={false};
            blocks.forEachValue(id->{
                var block=assets.getAsset(id);
                if(shapeId(block)!=null) conduitIds.add(id);
                if(ArchiveItemGate.isTaggedEndpoint(block)) endpoint[0]=true;
            });
            int x=section.getX()*ChunkUtil.SIZE,y=section.getY()*ChunkUtil.SIZE,z=section.getZ()*ChunkUtil.SIZE;
            if(!conduitIds.isEmpty()) for(int i=0;i<ChunkUtil.SIZE_BLOCKS;i++) {
                if(conduitIds.contains(blocks.get(i)))
                    refreshBlock(chunks,ref,blocks,x+ChunkUtil.xFromIndex(i),y+ChunkUtil.yFromIndex(i),z+ChunkUtil.zFromIndex(i));
            }
            if(endpoint[0]) for(var dir:StorageNetwork.DIR) {
                int nx=x+dir.x*ChunkUtil.SIZE,ny=y+dir.y*ChunkUtil.SIZE,nz=z+dir.z*ChunkUtil.SIZE;
                var adjacent=chunks.getChunkSectionReferenceAtBlock(nx,ny,nz);
                if(adjacent==null||!adjacent.isValid()) continue;
                var neighbor=store.getComponent(adjacent,BlockSection.getComponentType());
                if(neighbor==null) continue;
                int dx=dir.x<0?ChunkUtil.SIZE-1:0,dy=dir.y<0?ChunkUtil.SIZE-1:0,dz=dir.z<0?ChunkUtil.SIZE-1:0;
                for(int a=0;a<ChunkUtil.SIZE;a++) for(int b=0;b<ChunkUtil.SIZE;b++) {
                    if(dir.x!=0) refreshBlock(chunks,adjacent,neighbor,nx+dx,ny+a,nz+b);
                    else if(dir.y!=0) refreshBlock(chunks,adjacent,neighbor,nx+a,ny+dy,nz+b);
                    else refreshBlock(chunks,adjacent,neighbor,nx+a,ny+b,nz+dz);
                }
            }
        }

        private static void refreshBlock(ChunkStore chunks,Ref<ChunkStore> ref,BlockSection section,int x,int y,int z) {
            var block=BlockType.getAssetMap().getAsset(section.get(x,y,z));
            String shape=shapeId(block);
            if(shape==null) return;
            var base=BlockType.getAssetMap().getAsset(shape);
            if(base==null) return;
            var state=hasEndpoint(chunks,x,y,z,StorageNetwork.conduitPorts(shape,section.getRotationIndex(x,y,z)))
                ?ENDPOINT:"default";
            var desired=base.getBlockForState(state);
            if(desired!=null&&!desired.getId().equals(block.getId())) {
                BlockOperations.setBlockInteractionState(chunks,ref,x,y,z,base,state,true);
            }
        }
    }

    private static Optional<ConnectedBlockResult> result(BlockType block, RotationTuple rotation, RotationTuple relative) {
        return Optional.of(new ConnectedBlockResult(block.getId(), RotationTuple.compose(rotation, relative).index()));
    }

    private static BlockSection sectionAt(ChunkGrid grid, int x, int y, int z) {
        var ref = grid.getChunkSectionReferenceAtBlock(x, y, z);
        return ref == null || !ref.isValid() ? null : grid.getStore().getComponent(ref, BlockSection.getComponentType());
    }

    private static final class EndpointContext extends ConnectedBlockContext {
        private final Map<Vector3i, BlockType> fillers;
        private final Vector3i offset = new Vector3i();
        private RotationTuple rotation = RotationTuple.NONE;

        EndpointContext(ChunkGrid grid, PatternedConnectedBlockRuleSet rules, Vector3ic position,
                        Map<Vector3i, BlockType> fillers) {
            super(grid, rules, position, RotationTuple.NONE);
            this.fillers = fillers;
        }

        @Override public void setRotation(RotationTuple rotation) {
            super.setRotation(rotation);
            this.rotation = rotation;
        }

        @Override public BlockType getLocalBlockType(Vector3ic position) {
            rotation.applyRotationTo(offset.set(position));
            var endpoint = fillers.get(offset);
            return endpoint == null ? super.getLocalBlockType(position) : endpoint;
        }

        @Override public RotationTuple getLocalRotation(Vector3ic position) {
            rotation.applyRotationTo(offset.set(position));
            return fillers.containsKey(offset) ? RotationTuple.NONE : super.getLocalRotation(position);
        }
    }
}
