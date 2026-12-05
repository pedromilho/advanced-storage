package pedro.advancedstorage;

import com.hypixel.hytale.common.plugin.PluginIdentifier;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.plugin.PluginManager;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

final class EquivalencyEmc {
    private static final PluginIdentifier EQUIVALENCY=new PluginIdentifier("Pedro","Advanced Equivalency");
    private static final long UNAVAILABLE=-1L;
    private static final Values NONE=new Values(UNAVAILABLE,UNAVAILABLE);
    private static volatile Provider provider;
    private static HytaleLogger logger;

    private record Provider(MethodHandle item,MethodHandle stack) {}

    record Values(long unit,long stack) {
        String text() {
            if(unit==UNAVAILABLE) return "";
            return "EMC: "+unit+(stack==UNAVAILABLE?"":"\nStack EMC: "+stack);
        }
    }

    private EquivalencyEmc() {}

    static void connect(HytaleLogger log) {
        var plugin=PluginManager.get().getPlugin(EQUIVALENCY);
        if(plugin==null || !plugin.isEnabled()) return;
        try {
            var lookup=MethodHandles.publicLookup();
            var item=lookup.findVirtual(plugin.getClass(),"getItemEmc",MethodType.methodType(long.class,String.class)).bindTo(plugin);
            MethodHandle stack=null;
            try {
                stack=lookup.findVirtual(plugin.getClass(),"getStackEmc",MethodType.methodType(long.class,String.class,long.class)).bindTo(plugin);
            } catch(NoSuchMethodException | IllegalAccessException unavailable) {
                // Older versions can still supply the unit value.
            }
            logger=log;
            provider=new Provider(item,stack);
        } catch(NoSuchMethodException | IllegalAccessException unavailable) {
            // Installed versions without the integration API still support native tooltips.
        }
    }

    static Values values(String itemId,long quantity) {
        var current=provider;
        if(current==null) return NONE;
        try {
            long unit=(long)current.item().invokeExact(itemId);
            long stack=unit>0 && quantity>1 && current.stack()!=null
                ?(long)current.stack().invokeExact(itemId,quantity):UNAVAILABLE;
            return new Values(unit,stack);
        } catch(Error fatal) {
            throw fatal;
        } catch(Throwable failure) {
            provider=null;
            logger.atWarning().withCause(failure).log("Could not read item EMC from Advanced Equivalency");
            return NONE;
        }
    }

    static void disconnect() {
        provider=null;
    }
}
