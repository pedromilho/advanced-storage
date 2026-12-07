package pedro.advancedstorage;

import com.hypixel.hytale.server.core.io.handlers.*;
import com.hypixel.hytale.server.core.io.handlers.game.GamePacketHandler;
import com.hypixel.hytale.server.core.io.handlers.game.InventoryPacketHandler;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.windows.Window;
import com.hypixel.hytale.protocol.packets.window.ClientOpenWindow;
import com.hypixel.hytale.protocol.packets.window.WindowType;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageEvent;
import com.hypixel.hytale.protocol.packets.inventory.SmartMoveItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.PreventInventoryAccess;

/** Uses the game connection directly, including single-player Quiche connections. */
final class StorageInputHooks implements SubPacketHandler {
    private final IPacketHandler handler;
    StorageInputHooks(IPacketHandler handler) {this.handler=handler;}
    public void registerHandlers() {
        if(!(handler instanceof GamePacketHandler game)) return;
        var inventory=game.getSubPacketHandler(InventoryPacketHandler.class);
        IWorldPacketHandler.<SmartMoveItemStack>registerHandler(game,SmartMoveItemStack.PACKET_ID,(packet,playerRef,ref,world,store)->{
            if(store.getArchetype(ref).contains(PreventInventoryAccess.getComponentType())) return;
            var player=store.getComponent(ref,Player.getComponentType());
            if(player!=null) {
                var page=player.getPageManager().getCustomPage();
                if(page instanceof CatalogSettingsPage catalog && catalog.handleQuickMove(ref,packet)) return;
                if(page instanceof ConduitPage conduit && conduit.handleQuickMove(ref,packet)) return;
            }
            inventory.handle(packet);
        });
        IWorldPacketHandler.<com.hypixel.hytale.protocol.packets.window.CloseWindow>registerHandler(game,
            com.hypixel.hytale.protocol.packets.window.CloseWindow.PACKET_ID,(packet,playerRef,ref,world,store)->{
                var player=store.getComponent(ref,Player.getComponentType());
                var closed=CatalogSettingsPage.RECENTLY_CLOSED.get(playerRef.getUuid());
                if(player!=null&&closed!=null&&closed.contains(packet.id)&&player.getWindowManager().getWindow(packet.id)==null)return;
                game.handleCloseWindow(packet,playerRef,ref,world,store);
            });
        game.registerHandler(CustomPageEvent.PACKET_ID, packet->{
            var event=(CustomPageEvent)packet;
            var page=CatalogSettingsPage.OPEN.get(game.getPlayerRef().getUuid());
            if(page!=null && page.observedPackets.add("NativeCustomPage/"+event.type)) CatalogSettingsPage.LOGGER.atInfo().log("[AdvancedStorage/Input] NativeCustomPage/%s",event.type);
            game.handle(event);
        });
        IWorldPacketHandler.<ClientOpenWindow>registerHandler(game,ClientOpenWindow.PACKET_ID,(packet,playerRef,ref,world,store)->{
            var player=store.getComponent(ref,Player.getComponentType());
            if(player==null) return;
            if(packet.type==WindowType.PocketCrafting && player.getPageManager().getCustomPage() instanceof TransmitterPage page) {page.dismiss();return;}
            if(player.getPageManager().getCustomPage() instanceof CatalogSettingsPage page) {
                CatalogSettingsPage.LOGGER.atInfo().log("[AdvancedStorage/Input] NativeOpenWindow/%s",packet.type);
                if(packet.type==WindowType.PocketCrafting) {page.close();return;}
            }
            var prevented=com.hypixel.hytale.server.core.modules.entity.EntityModule.get().getPreventInventoryAccessComponentType();
            if(prevented!=null && store.getArchetype(ref).contains(prevented)) return;
            var supplier=Window.CLIENT_REQUESTABLE_WINDOW_TYPES.get(packet.type);
            if(supplier==null) return;
            var update=player.getWindowManager().clientOpenWindow(ref,supplier.get(),store);
            if(update!=null) game.writeNoCache(update);
        });
    }
}
