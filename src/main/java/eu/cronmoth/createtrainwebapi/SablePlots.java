package eu.cronmoth.createtrainwebapi;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.util.List;

/**
 * Tells whether a position lies inside the plot of a loaded Sable sub-level.
 *
 * Physics Assembler vehicles keep their internal Create entities in Sable's
 * remote "plotyard". Those entities are part of the vehicle (shown by the
 * separate sablevehiclewebapi mod), so /contraptions skips them.
 *
 * Sable is reached through reflection so this mod doesn't depend on it.
 */
final class SablePlots {
    private static volatile boolean initialized;
    private static volatile boolean available;
    private static MethodHandle getContainerHandle;
    private static MethodHandle getAllSubLevelsHandle;

    private SablePlots() {
    }

    static boolean contains(ServerLevel level, Vec3 position) {
        if (!init()) return false;

        List<?> subLevels;
        try {
            Object container = getContainerHandle.invoke(level);
            if (container == null) return false;
            Object value = getAllSubLevelsHandle.invoke(container);
            subLevels = value instanceof List<?> list ? list : List.of();
        } catch (LinkageError e) {
            disable(e);
            return false;
        } catch (Throwable e) {
            return false;
        }

        for (Object subLevel : subLevels) {
            try {
                Object plot = invoke(subLevel, "getPlot");
                if (invoke(plot, "contains", position) instanceof Boolean inside && inside) {
                    return true;
                }
            } catch (Exception | LinkageError ignored) {
            }
        }
        return false;
    }

    private static synchronized boolean init() {
        if (initialized) return available;
        initialized = true;
        if (!ModList.get().isLoaded("sable")) return false;

        try {
            Class<?> containerClass = Class.forName("dev.ryanhcode.sable.api.sublevel.SubLevelContainer");
            Class<?> serverContainerClass = Class.forName("dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer");
            // Use exact MethodHandles instead of Class#getMethods: SubLevelContainer
            // also declares getContainer(ClientLevel), and reflecting over the whole
            // method table on a dedicated server fails with NoClassDefFoundError.
            MethodHandles.Lookup lookup = MethodHandles.publicLookup();
            getContainerHandle = lookup.findStatic(containerClass, "getContainer",
                    MethodType.methodType(serverContainerClass, ServerLevel.class));
            getAllSubLevelsHandle = lookup.findVirtual(containerClass, "getAllSubLevels",
                    MethodType.methodType(List.class));
            available = true;
        } catch (ReflectiveOperationException | LinkageError e) {
            CreateTrainWebAPIMod.LOGGER.error(
                    "Sable is loaded but its sub-level API could not be initialized; contraptions on Sable vehicles won't be filtered",
                    e
            );
        }
        return available;
    }

    private static void disable(LinkageError e) {
        if (!available) return;
        available = false;
        CreateTrainWebAPIMod.LOGGER.error("Sable sub-level lookup failed; no longer filtering contraptions on Sable vehicles", e);
    }

    private static Object invoke(Object target, String name, Object... args) throws Exception {
        for (Method method : target.getClass().getMethods()) {
            if (!method.getName().equals(name) || method.getParameterCount() != args.length) continue;
            Class<?>[] types = method.getParameterTypes();
            boolean compatible = true;
            for (int i = 0; i < types.length; i++) {
                if (args[i] != null && !types[i].isAssignableFrom(args[i].getClass())) {
                    compatible = false;
                    break;
                }
            }
            if (compatible) return method.invoke(target, args);
        }
        throw new NoSuchMethodException(target.getClass().getName() + "#" + name);
    }
}
