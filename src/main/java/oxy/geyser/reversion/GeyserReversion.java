package oxy.geyser.reversion;

import com.github.blackjack200.ouranos.ProtocolInfo;
import com.github.blackjack200.ouranos.shaded.protocol.bedrock.codec.v575.Bedrock_v575;
import net.lenni0451.classtransform.TransformerManager;
import net.lenni0451.classtransform.utils.FailStrategy;
import net.lenni0451.reflect.Agents;
import org.cloudburstmc.protocol.bedrock.codec.BedrockCodec;
import org.cloudburstmc.protocol.bedrock.codec.v2168.Bedrock_v2168_hotfix4;
import org.geysermc.event.subscribe.Subscribe;
import org.geysermc.geyser.GeyserImpl;
import org.geysermc.geyser.api.event.lifecycle.GeyserPostInitializeEvent;
import org.geysermc.geyser.api.event.lifecycle.GeyserPostReloadEvent;
import org.geysermc.geyser.api.event.lifecycle.GeyserPreInitializeEvent;
import org.geysermc.geyser.api.extension.Extension;
import org.geysermc.geyser.api.extension.ExtensionLogger;
import org.geysermc.geyser.configuration.GeyserConfig;
import org.geysermc.geyser.network.bedrock.GameProtocol;
import oxy.geyser.reversion.config.Config;
import oxy.geyser.reversion.config.ConfigLoader;
import oxy.geyser.reversion.handler.SessionInstaller;
import oxy.geyser.reversion.transformer.BaseBedrockCodecHelperTransformer;
import oxy.geyser.reversion.transformer.GeyserServerInitializerTransformer;
import oxy.geyser.reversion.util.BridgeCodecSelector;
import oxy.geyser.reversion.util.BridgeMappingAudit;
import oxy.geyser.reversion.util.ClassLoaderPriorityUtil;
import oxy.geyser.reversion.util.CodecUtil;
import oxy.geyser.reversion.util.GeyserExtensionClassProvider;
import oxy.geyser.reversion.util.LegacyRakNetSupport;

import java.util.function.Consumer;

/**
 * Entry point. Implements {@link Consumer} only so the transport-independent session hook (inlined into Geyser's
 * class loader) can hand new Bedrock sessions to the extension without seeing its classes.
 */
public class GeyserReversion implements Extension, Consumer<Object> {
    static final String SESSION_INITIALIZER = "org.geysermc.geyser.network.GeyserServerInitializer";
    static final String CODEC_HELPER = "org.cloudburstmc.protocol.bedrock.codec.BaseBedrockCodecHelper";

    public static ExtensionLogger LOGGER;

    public static BedrockCodec BRIDGE_GEYSER_CODEC = CodecUtil.rebuildCodec(Bedrock_v2168_hotfix4.CODEC);

    public static Config CONFIG;

    /** The codec helper transformer failed: clients before 1.19.50 cannot be supported. */
    public static boolean INJECTION_FAILED = false;

    /** Whether {@code GeyserServerInitializer#initSession} offers new sessions to this extension. */
    private static volatile boolean SESSION_HOOK_INSTALLED = false;
    private static volatile boolean CODEC_HELPER_PATCHED = false;

    private static volatile boolean TRANSLATION_READY = false;

    public static boolean isTranslationReady() {
        return TRANSLATION_READY;
    }

    @Subscribe
    public void onGeyserPreInitializeEvent(GeyserPreInitializeEvent event) {
        LOGGER = this.logger();
        ClassLoaderPriorityUtil.loadOverridingJars(this);
        try {
            TransformerManager transformerManager = new TransformerManager(new GeyserExtensionClassProvider());
            // Never terminate the server because a Geyser class changed shape; leave that class untouched instead.
            transformerManager.setFailStrategy(FailStrategy.CANCEL);
            transformerManager.addPostTransformConsumer((className, bytecode) -> {
                String name = className.replace('/', '.');
                if (SESSION_INITIALIZER.equals(name)) {
                    SESSION_HOOK_INSTALLED = true;
                } else if (CODEC_HELPER.equals(name)) {
                    CODEC_HELPER_PATCHED = true;
                }
            });
            transformerManager.addTransformer(BaseBedrockCodecHelperTransformer.class.getName());
            transformerManager.addTransformer(GeyserServerInitializerTransformer.class.getName());
            // Load the target first so it is retransformed rather than transformed while being defined.
            Class.forName(SESSION_INITIALIZER, false, GeyserImpl.class.getClassLoader());
            Class.forName(CODEC_HELPER, false, GeyserImpl.class.getClassLoader());
            transformerManager.hookInstrumentation(Agents.getInstrumentation());
        } catch (Throwable e) {
            INJECTION_FAILED = true;
            LOGGER.error("Code injection failed. Legacy Bedrock translation is disabled; native clients are unaffected. "
                    + "Versions below " + Bedrock_v575.CODEC.getMinecraftVersion() + " would need it in any case.", e);
        }
    }

    @Subscribe
    public void onGeyserPostInitializeEvent(GeyserPostInitializeEvent event) {
        this.enable();
    }

    @Subscribe
    public void onGeyserPostReloadEvent(GeyserPostReloadEvent event) {
        // Geyser recreated its listeners and may have reloaded mappings.
        this.enable();
    }

    private synchronized void enable() {
        TRANSLATION_READY = false;
        try {
            CONFIG = ConfigLoader.load(this, GeyserReversion.class, Config.class);
        } catch (Exception e) {
            LOGGER.error("Could not load config.yml; legacy Bedrock translation is disabled.", e);
            return;
        }

        if (!CODEC_HELPER_PATCHED && !INJECTION_FAILED) {
            INJECTION_FAILED = true;
            LOGGER.warning("The Bedrock codec helper could not be patched; versions below "
                    + Bedrock_v575.CODEC.getMinecraftVersion() + " will be refused.");
        }
        if (!SESSION_HOOK_INSTALLED) {
            LOGGER.error("The Bedrock session hook could not be installed. Legacy Bedrock translation is disabled; "
                    + "native clients are unaffected. Check that this Geyser build is supported by this extension.");
            return;
        }

        final BedrockCodec bridge;
        try {
            bridge = resolveBridgeCodec();
            int verifiedItems = BridgeMappingAudit.verifyItems(bridge.getProtocolVersion());
            LOGGER.info("Verified " + verifiedItems + " vanilla bridge item runtime IDs against Geyser mappings.");
            int verifiedBlocks = BridgeMappingAudit.verifyBlocks(bridge.getProtocolVersion());
            LOGGER.info("Verified " + verifiedBlocks + " bridge block runtime states against Geyser mappings.");
        } catch (RuntimeException e) {
            // Fail safe: never alias mismatching mappings. Native clients keep working.
            LOGGER.error("Legacy Bedrock translation is disabled: " + e.getMessage());
            return;
        }
        BRIDGE_GEYSER_CODEC = bridge;
        LOGGER.info("Using Bedrock bridge codec " + bridge.getMinecraftVersion()
                + " (" + bridge.getProtocolVersion() + ") for translated clients.");

        final GeyserImpl geyser = GeyserImpl.getInstance();
        final GeyserConfig.BedrockConfig bedrock = geyser.config().bedrock();
        if (bedrock.transport().raknet()) {
            LegacyRakNetSupport.enable(geyser);
        } else {
            LOGGER.warning("Geyser's Bedrock transport is \"" + bedrock.transport().name().toLowerCase(java.util.Locale.ROOT)
                    + "\": only NetherNet is listening. Bedrock clients older than "
                    + GameProtocol.getAllSupportedBedrockVersions().split(",")[0].trim()
                    + " connect over RakNet, so they cannot reach this server. Set bedrock.transport to \"both\" "
                    + "with a separate bedrock.webrtc-port to serve them.");
        }
        TRANSLATION_READY = true;
    }

    /** Session hook callback; see {@link GeyserServerInitializerTransformer}. */
    @Override
    public void accept(Object bedrockServerSession) {
        if (TRANSLATION_READY) {
            SessionInstaller.install(bedrockServerSession);
        }
    }

    private BedrockCodec resolveBridgeCodec() {
        return BridgeCodecSelector.select(DuplicatedProtocolInfo.getPacketCodecs(),
                protocol -> GameProtocol.getBedrockCodec(protocol) != null,
                protocol -> ProtocolInfo.getPacketCodec(protocol) != null);
    }
}
