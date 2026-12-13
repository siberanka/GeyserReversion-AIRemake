package oxy.geyser.reversion;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import io.netty.channel.ChannelFuture;
import net.lenni0451.classtransform.TransformerManager;
import net.lenni0451.classtransform.utils.FailStrategy;
import oxy.geyser.reversion.util.GeyserExtensionClassProvider;
import org.cloudburstmc.protocol.bedrock.BedrockServerSession;
import org.cloudburstmc.protocol.bedrock.packet.ClientToServerHandshakePacket;
import org.cloudburstmc.protocol.bedrock.packet.LoginPacket;
import org.cloudburstmc.protocol.bedrock.packet.RequestNetworkSettingsPacket;
import org.geysermc.event.subscribe.Subscribe;
import org.geysermc.geyser.GeyserImpl;
import org.geysermc.geyser.api.event.lifecycle.GeyserPostInitializeEvent;
import org.geysermc.geyser.api.event.lifecycle.GeyserPostReloadEvent;
import org.geysermc.geyser.api.event.lifecycle.GeyserPreInitializeEvent;
import org.geysermc.geyser.configuration.GeyserConfig;
import org.geysermc.geyser.network.GeyserServerInitializer;
import org.geysermc.geyser.network.RaknetServer;
import org.geysermc.geyser.network.bedrock.GameProtocol;
import org.geysermc.geyser.network.bedrock.LoginPacketHandler;
import org.geysermc.geyser.network.bedrock.nethernet.NetherNetChannelInitialiser;
import org.geysermc.geyser.network.bedrock.raknet.RakServerInitializer;
import org.geysermc.geyser.session.GeyserSession;
import org.geysermc.geyser.session.UpstreamSession;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import oxy.geyser.reversion.config.Config;
import oxy.geyser.reversion.handler.TranslatorLoginHandler;
import oxy.geyser.reversion.handler.TranslatorSendListener;
import oxy.geyser.reversion.transformer.GeyserServerInitializerTransformer;

import java.io.InputStream;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/** Every Geyser internal the extension relies on, checked against the exact Geyser build it is compiled for. */
class GeyserInternalCompatibilityTest {
    @Test
    void lifecycleHandlersRemainSubscribed() throws Exception {
        assertNotNull(GeyserReversion.class.getMethod("onGeyserPreInitializeEvent", GeyserPreInitializeEvent.class)
                .getAnnotation(Subscribe.class));
        assertNotNull(GeyserReversion.class.getMethod("onGeyserPostInitializeEvent", GeyserPostInitializeEvent.class)
                .getAnnotation(Subscribe.class));
        assertNotNull(GeyserReversion.class.getMethod("onGeyserPostReloadEvent", GeyserPostReloadEvent.class)
                .getAnnotation(Subscribe.class));
        assertTrue(Consumer.class.isAssignableFrom(GeyserReversion.class), "session hook entry point");
    }

    @Test
    void everyTransportCreatesSessionsThroughTheHookedMethod() throws Exception {
        var initSession = GeyserServerInitializer.class.getDeclaredMethod("initSession", BedrockServerSession.class);
        assertFalse(Modifier.isAbstract(initSession.getModifiers()));
        for (Class<?> transport : new Class<?>[]{RakServerInitializer.class, NetherNetChannelInitialiser.class}) {
            assertTrue(GeyserServerInitializer.class.isAssignableFrom(transport), transport.getName());
            assertThrows(NoSuchMethodException.class,
                    () -> transport.getDeclaredMethod("initSession", BedrockServerSession.class),
                    transport.getSimpleName() + " must not bypass the shared session hook");
        }
        assertEquals(GeyserServerInitializer.class.getName(), GeyserReversion.SESSION_INITIALIZER);
    }

    @Test
    void sessionHookTransformsTheRealGeyserClass() throws Exception {
        // The production provider: outside a running Geyser it must still resolve JDK and Geyser classes.
        var manager = new TransformerManager(new GeyserExtensionClassProvider());
        manager.setFailStrategy(FailStrategy.CANCEL);
        var transformed = new AtomicBoolean();
        manager.addPostTransformConsumer((name, bytes) -> transformed.set(true));
        manager.addTransformer(GeyserServerInitializerTransformer.class.getName());

        byte[] original;
        try (InputStream in = GeyserServerInitializer.class.getResourceAsStream("GeyserServerInitializer.class")) {
            original = in.readAllBytes();
        }
        byte[] result = manager.transform(GeyserServerInitializer.class.getName(), original);
        assertNotNull(result, "the transformer must apply to this Geyser build");
        assertTrue(transformed.get());

        // Inlined: no member may be added (required to retransform an already loaded class).
        assertEquals(memberCount(original), memberCount(result));
        // The injected code only touches Geyser API and JDK types and asks for this extension by id.
        String text = new String(result, java.nio.charset.StandardCharsets.ISO_8859_1);
        assertTrue(text.contains("geyser-reversion"));
        assertTrue(text.contains("java/util/function/Consumer"));
        assertFalse(text.contains("oxy/geyser/reversion"), "Geyser's class loader cannot see extension classes");

        // The JVM must accept the rewritten class (stack map frames included).
        var loader = new ClassLoader(GeyserServerInitializer.class.getClassLoader()) {
            @Override
            protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                if (name.equals(GeyserServerInitializer.class.getName())) {
                    synchronized (getClassLoadingLock(name)) {
                        Class<?> loaded = findLoadedClass(name);
                        return loaded != null ? loaded : defineClass(name, result, 0, result.length);
                    }
                }
                return super.loadClass(name, resolve);
            }
        };
        Class<?> verified = Class.forName(GeyserServerInitializer.class.getName(), true, loader);
        assertNotNull(verified.getDeclaredMethod("initSession", BedrockServerSession.class));
    }

    @Test
    void classProviderResolvesBootstrapAndGeyserClasses() throws Exception {
        var provider = new GeyserExtensionClassProvider();
        for (String name : new String[]{"java.lang.Throwable", "java.lang.Object", "java.util.function.Consumer",
                GeyserServerInitializer.class.getName(), BedrockServerSession.class.getName()}) {
            byte[] bytes = provider.getClass(name);
            assertTrue(bytes.length > 4 && (bytes[0] & 0xFF) == 0xCA && (bytes[1] & 0xFF) == 0xFE, name);
        }
        assertThrows(ClassNotFoundException.class, () -> provider.getClass("oxy.geyser.reversion.DoesNotExist"));
    }

    @Test
    void extensionIdMatchesTheHook() throws Exception {
        try (InputStream input = getClass().getClassLoader().getResourceAsStream("extension.yml")) {
            assertNotNull(input);
            String yml = new String(input.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            assertTrue(yml.lines().anyMatch(line -> line.trim().equals("id: geyser-reversion")));
            assertTrue(yml.lines().anyMatch(line -> line.trim().equals("main: " + GeyserReversion.class.getName())));
        }
    }

    @Test
    void loginHandlerCanBeExtendedAndCarriesItsSession() throws Exception {
        assertFalse(Modifier.isFinal(LoginPacketHandler.class.getModifiers()));
        assertTrue(Modifier.isPublic(LoginPacketHandler.class.getConstructor(GeyserImpl.class, GeyserSession.class)
                .getModifiers()));
        assertEquals(LoginPacketHandler.class, TranslatorLoginHandler.class.getSuperclass());
        for (var packet : new Class<?>[]{RequestNetworkSettingsPacket.class, LoginPacket.class,
                ClientToServerHandshakePacket.class}) {
            var method = LoginPacketHandler.class.getMethod("handle", packet);
            assertFalse(Modifier.isFinal(method.getModifiers()), packet.getSimpleName());
            assertEquals(LoginPacketHandler.class, method.getDeclaringClass(), packet.getSimpleName());
        }
        boolean hasSession = false;
        for (Class<?> type = LoginPacketHandler.class; type != null; type = type.getSuperclass()) {
            hasSession |= Arrays.stream(type.getDeclaredFields()).anyMatch(f -> f.getType() == GeyserSession.class);
        }
        assertTrue(hasSession, "SessionInstaller reads the GeyserSession from Geyser's login handler");
    }

    @Test
    void upstreamSessionCanBeReplacedAndKeepsItsHooks() throws Exception {
        assertEquals(1, Arrays.stream(GeyserSession.class.getDeclaredFields())
                .filter(f -> f.getType() == UpstreamSession.class).count());
        assertNotNull(UpstreamSession.class.getConstructor(BedrockServerSession.class));
        for (String name : new String[]{"sendPacket", "sendPacketImmediately", "queuePostStartGamePacket"}) {
            var method = UpstreamSession.class.getMethod(name, org.cloudburstmc.protocol.bedrock.packet.BedrockPacket.class);
            assertFalse(Modifier.isFinal(method.getModifiers()), name);
            assertEquals(TranslatorSendListener.class,
                    TranslatorSendListener.class.getMethod(name, method.getParameterTypes()).getDeclaringClass(),
                    "every upstream write must be translated: " + name);
        }
        assertEquals(TranslatorSendListener.class,
                TranslatorSendListener.class.getMethod("sendPostStartGamePackets").getDeclaringClass());
        assertEquals(TranslatorSendListener.class,
                TranslatorSendListener.class.getMethod("getProtocolVersion").getDeclaringClass());
    }

    @Test
    void rakNetListenerAndTransportSettingsAreReachable() {
        assertEquals(RaknetServer.class, getGeyserServerType());
        assertTrue(Arrays.stream(RaknetServer.class.getDeclaredFields()).anyMatch(f -> f.getType() == ChannelFuture[].class));
        assertTrue(GeyserConfig.BedrockConfig.Transport.BOTH.raknet());
        assertFalse(GeyserConfig.BedrockConfig.Transport.NETHERNET.raknet());
    }

    @Test
    void currentGeyserCatalogMatchesTheReferenceBuild() {
        assertEquals(2259, GameProtocol.DEFAULT_BEDROCK_PROTOCOL);
        for (int protocol : new int[]{2168, 2169, 2193, 2225, 2259}) {
            assertNotNull(GameProtocol.getBedrockCodec(protocol), "native " + protocol);
        }
        assertNull(GameProtocol.getBedrockCodec(1001), "26.30 left Geyser 2.12.2 and is translated");
        assertTrue(GameProtocol.getAllSupportedBedrockVersions().startsWith("26.40"));
        assertTrue(GameProtocol.getAllSupportedBedrockVersions().contains("26.70"));
    }

    @Test
    void existingConfigurationSchemaAndDefaultsArePreserved() throws Exception {
        try (InputStream input = getClass().getClassLoader().getResourceAsStream("config.yml")) {
            assertNotNull(input);
            Config config = new ObjectMapper(new YAMLFactory())
                    .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                    .readValue(input, Config.class);
            assertFalse(config.debugMode());
            assertEquals(-1, config.minProtocolId());
            assertNotNull(config.blockProtocols());
            assertTrue(config.blockProtocols().isEmpty());
            assertFalse(config.minProtocolKick().isBlank());
            assertFalse(config.versionNotSupportedKick().isBlank());
            assertFalse(config.blockedProtocolKick().isBlank());
        }
    }

    private static Class<?> getGeyserServerType() {
        try {
            return GeyserImpl.class.getMethod("getGeyserServer").getReturnType();
        } catch (NoSuchMethodException e) {
            return null;
        }
    }

    private static int memberCount(byte[] bytes) {
        int[] count = {0};
        new ClassReader(bytes).accept(new ClassVisitor(Opcodes.ASM9) {
            @Override public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
                count[0]++;
                return null;
            }
            @Override public org.objectweb.asm.FieldVisitor visitField(int access, String name, String descriptor, String signature, Object value) {
                count[0]++;
                return null;
            }
        }, ClassReader.SKIP_CODE);
        return count[0];
    }
}
