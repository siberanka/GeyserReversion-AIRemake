package oxy.geyser.reversion.transformer;

import net.lenni0451.classtransform.annotations.CInline;
import net.lenni0451.classtransform.annotations.CTarget;
import net.lenni0451.classtransform.annotations.CTransformer;
import net.lenni0451.classtransform.annotations.injection.CInject;
import org.cloudburstmc.protocol.bedrock.BedrockServerSession;
import org.geysermc.geyser.api.GeyserApi;
import org.geysermc.geyser.network.GeyserServerInitializer;

/**
 * Transport-independent session hook.
 * <p>
 * Every Bedrock transport Geyser offers (RakNet, NetherNet with built-in or external signaling, and both together)
 * creates its sessions through {@link GeyserServerInitializer#initSession(BedrockServerSession)}. After Geyser has
 * installed its own login handler, the extension is offered the new session so it can take over legacy clients.
 * <p>
 * The code is inlined into a class owned by Geyser's class loader, which cannot see extension classes. It therefore
 * only uses Geyser API and JDK types and reaches the extension through {@link java.util.function.Consumer}.
 * Being inlined, it adds no members and is safe for retransformation of an already loaded class.
 */
@CTransformer(GeyserServerInitializer.class)
public class GeyserServerInitializerTransformer {
    @CInline
    @CInject(method = "initSession", target = @CTarget("RETURN"))
    @SuppressWarnings({"unchecked", "rawtypes"})
    public void reversion$offerSession(final BedrockServerSession bedrockServerSession) {
        try {
            Object extension = GeyserApi.api().extensionManager().extension("geyser-reversion");
            if (extension instanceof java.util.function.Consumer) {
                ((java.util.function.Consumer) extension).accept(bedrockServerSession);
            }
        } catch (Throwable ignored) {
            // Never let the extension break Geyser's own session setup; the session stays native.
        }
    }
}
