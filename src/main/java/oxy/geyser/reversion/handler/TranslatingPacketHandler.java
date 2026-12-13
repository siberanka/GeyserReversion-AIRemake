package oxy.geyser.reversion.handler;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import lombok.Getter;
import org.cloudburstmc.protocol.bedrock.BedrockServerSession;
import org.cloudburstmc.protocol.bedrock.packet.BedrockPacket;
import org.cloudburstmc.protocol.bedrock.packet.BedrockPacketHandler;
import org.cloudburstmc.protocol.common.PacketSignal;
import org.geysermc.geyser.session.GeyserSession;
import oxy.geyser.reversion.session.GeyserTranslatedUser;
import oxy.geyser.reversion.util.TranslationFailures;

/**
 * Translates every serverbound packet of a legacy client to the bridge protocol and passes it, unchanged in every
 * other respect, to the handler Geyser installed. Geyser's own handler stays in charge of all game logic, so new
 * Geyser releases keep working without copying their handlers into this extension.
 */
public final class TranslatingPacketHandler implements BedrockPacketHandler {
    @Getter
    private final BedrockPacketHandler delegate;
    private final GeyserTranslatedUser user;
    private final GeyserSession session;
    private final TranslationFailures failures;

    private TranslatingPacketHandler(BedrockPacketHandler delegate, GeyserTranslatedUser user, GeyserSession session) {
        this.delegate = delegate;
        this.user = user;
        this.session = session;
        this.failures = user.getFailures();
    }

    /**
     * Wraps the session's current handler unless it already is one of ours. Safe to call repeatedly.
     *
     * @return whether a wrapper was installed by this call
     */
    public static boolean wrap(GeyserSession session, GeyserTranslatedUser user) {
        BedrockServerSession upstream = session.getUpstream().getSession();
        BedrockPacketHandler current = upstream.getPacketHandler();
        if (current == null || TranslatorLoginHandler.isOwn(current)) {
            return false;
        }
        upstream.setPacketHandler(new TranslatingPacketHandler(current, user, session));
        return true;
    }

    @Override
    public PacketSignal handlePacket(BedrockPacket packet) {
        if (session.isClosed()) {
            return PacketSignal.HANDLED;
        }
        final ByteBuf input = Unpooled.buffer(), output = Unpooled.buffer();
        BedrockPacket translated;
        try {
            user.encodeClient(packet, input);
            final int oldId = user.getCloudburstClientCodec().getPacketDefinition(packet.getClass()).getId();
            final Integer newId = user.translateServerbound(input, output, oldId);
            if (newId == null) {
                return PacketSignal.HANDLED;
            }
            translated = user.decodeServer(output, newId);
        } catch (Exception exception) {
            failures.report(session, packet, "serverbound", exception);
            return PacketSignal.HANDLED;
        } finally {
            input.release();
            output.release();
        }

        if (!user.isAuthenticated() && session.isLoggedIn()) {
            user.setAuthenticated(true);
        }
        return delegate.handlePacket(translated);
    }

    @Override
    public void onDisconnect(CharSequence reason) {
        delegate.onDisconnect(reason);
    }
}
