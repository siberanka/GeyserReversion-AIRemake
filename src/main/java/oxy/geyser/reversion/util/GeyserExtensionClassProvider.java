package oxy.geyser.reversion.util;

import net.lenni0451.classtransform.utils.tree.IClassProvider;
import org.geysermc.geyser.GeyserImpl;
import org.geysermc.geyser.api.extension.ExtensionLoader;
import org.jetbrains.annotations.NotNull;

import javax.annotation.Nonnull;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import static net.lenni0451.classtransform.utils.ASMUtils.slash;

/**
 * Supplies class bytes to ClassTransform, e.g. for stack-frame computation. Geyser's extension loader is asked
 * first; Geyser's and this extension's class loaders and finally the JDK (bootstrap classes such as
 * {@code java.lang.Throwable}, which have no class loader) are the fallbacks.
 */
public class GeyserExtensionClassProvider implements IClassProvider {
    @Override
    @Nonnull
    public byte[] getClass(@NotNull String name) throws ClassNotFoundException {
        List<ClassLoader> loaders = new ArrayList<>(3);
        try {
            ExtensionLoader extensionLoader = GeyserImpl.getInstance().getExtensionManager().extensionLoader();
            Method classByName = extensionLoader.getClass().getDeclaredMethod("classByName", String.class);
            classByName.setAccessible(true);
            Class<?> klass = (Class<?>) classByName.invoke(extensionLoader, name);
            if (klass != null && klass.getClassLoader() != null) {
                loaders.add(klass.getClassLoader());
            }
        } catch (Throwable ignored) {
            // Not an extension or Geyser class: use the fallbacks below.
        }
        loaders.add(GeyserImpl.class.getClassLoader());
        loaders.add(GeyserExtensionClassProvider.class.getClassLoader());
        return read(name, loaders);
    }

    static byte[] read(String name, List<ClassLoader> loaders) throws ClassNotFoundException {
        String path = slash(name) + ".class";
        try {
            for (ClassLoader loader : loaders) {
                if (loader == null) {
                    continue;
                }
                try (InputStream is = loader.getResourceAsStream(path)) {
                    if (is != null) {
                        return is.readAllBytes();
                    }
                }
            }
            try (InputStream is = ClassLoader.getSystemResourceAsStream(path)) {
                if (is != null) {
                    return is.readAllBytes();
                }
            }
            try (InputStream is = Object.class.getResourceAsStream("/" + path)) {
                if (is != null) {
                    return is.readAllBytes();
                }
            }
        } catch (Throwable t) {
            throw new ClassNotFoundException(name, t);
        }
        throw new ClassNotFoundException(name);
    }

    @Override
    @Nonnull
    public Map<String, Supplier<byte[]>> getAllClasses() {
        return Map.of();
    }
}
