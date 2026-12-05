package pedro.advancedstorage;

import com.hypixel.hytale.common.plugin.PluginIdentifier;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.plugin.PluginManager;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

final class EquivalencyEmc {
    private static final PluginIdentifier EQUIVALENCY=new PluginIdentifier("Pedro","Advanced Equivalency");
    static final long UNAVAILABLE=-1L;
    private static volatile MethodHandle lookup;
    private static HytaleLogger logger;

    private EquivalencyEmc() {}

    static void connect(HytaleLogger log) {
        var plugin=PluginManager.get().getPlugin(EQUIVALENCY);
        if(plugin==null || !plugin.isEnabled()) return;
        try {
            var method=MethodHandles.publicLookup().findVirtual(plugin.getClass(),"getItemEmc",MethodType.methodType(long.class,String.class));
            logger=log;
            lookup=method.bindTo(plugin);
        } catch(NoSuchMethodException | IllegalAccessException unavailable) {
            // Installed versions without the integration API still support native tooltips.
        }
    }

    static long value(String itemId) {
        var provider=lookup;
        if(provider==null) return UNAVAILABLE;
        try {
            return (long)provider.invokeExact(itemId);
        } catch(Error fatal) {
            throw fatal;
        } catch(Throwable failure) {
            lookup=null;
            logger.atWarning().withCause(failure).log("Could not read item EMC from Advanced Equivalency");
            return UNAVAILABLE;
        }
    }

    static void disconnect() {
        lookup=null;
    }
}
