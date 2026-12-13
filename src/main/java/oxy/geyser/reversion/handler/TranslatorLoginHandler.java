package oxy.geyser.reversion.handler;

import com.github.blackjack200.ouranos.ProtocolInfo;
import com.github.blackjack200.ouranos.shaded.protocol.bedrock.codec.v554.Bedrock_v554;
import com.github.blackjack200.ouranos.shaded.protocol.bedrock.codec.v575.Bedrock_v575;
import io.netty.channel.Channel;
import lombok.Getter;
import org.cloudburstmc.netty.channel.raknet.config.RakChannelOption;
import org.cloudburstmc.protocol.bedrock.BedrockServerSession;
import org.cloudburstmc.protocol.bedrock.codec.BedrockCodec;
import org.cloudburstmc.protocol.bedrock.codec.compat.BedrockCompat;
import org.cloudburstmc.protocol.bedrock.data.PacketCompressionAlgorithm;
import org.cloudburstmc.protocol.bedrock.netty.codec.compression.CompressionCodec;
import org.cloudburstmc.protocol.bedrock.netty.initializer.BedrockChannelInitializer;
import org.cloudburstmc.protocol.bedrock.packet.BedrockPacket;
import org.cloudburstmc.protocol.bedrock.packet.BedrockPacketHandler;
import org.cloudburstmc.protocol.bedrock.packet.ClientToServerHandshakePacket;
import org.cloudburstmc.protocol.bedrock.packet.LoginPacket;
import org.cloudburstmc.protocol.bedrock.packet.RequestNetworkSettingsPacket;
import org.cloudburstmc.protocol.common.PacketSignal;
import org.geysermc.geyser.GeyserImpl;
import org.geysermc.geyser.network.bedrock.GameProtocol;
import org.geysermc.geyser.network.bedrock.LoginPacketHandler;
import org.geysermc.geyser.session.GeyserSession;
import oxy.geyser.reversion.DuplicatedProtocolInfo;
import oxy.geyser.reversion.GeyserReversion;
import oxy.geyser.reversion.session.GeyserTranslatedUser;
import oxy.geyser.reversion.util.GeyserUtil;

import java.util.List;

/**
 * Geyser's own login handler, extended only where a legacy client differs.
 * <p>
 * Native clients are not touched at all. A legacy client is presented to Geyser as the bridge protocol: Geyser runs
 * its normal login (Xbox/Floodgate/offline authentication, encryption, NetherNet identity binding, resource packs)
 * while the wire keeps the client's real codec and every packet is translated by Ouranos. Once Geyser hands the
 * connection to its game packet handler, that handler is wrapped in {@link TranslatingPacketHandler}.
 */
public class TranslatorLoginHandler extends LoginPacketHandler {
    @Getter
    private GeyserTranslatedUser user;
    private int clientProtocol = -1;
    private boolean networkSettingsRequested;

    public TranslatorLoginHandler(GeyserImpl geyser, GeyserSession session) {
        super(geyser, session);
    }

    @Override
    public PacketSignal handlePacket(BedrockPacket packet) {
        // Clients before 1.19.30 (protocol 554) log in without RequestNetworkSettings.
        if (packet instanceof LoginPacket login && !networkSettingsRequested && user == null
                && login.getProtocolVersion() < Bedrock_v554.CODEC.getProtocolVersion()
                && GameProtocol.getBedrockCodec(login.getProtocolVersion()) == null) {
            if (rejected(login.getProtocolVersion())) {
                return PacketSignal.HANDLED;
            }
            startTranslation(login.getProtocolVersion());
            RequestNetworkSettingsPacket synthetic = new RequestNetworkSettingsPacket();
            synthetic.setProtocolVersion(GeyserReversion.BRIDGE_GEYSER_CODEC.getProtocolVersion());
            super.handlePacket(synthetic); // advances Geyser's login stage; the reply is dropped for this client
            restoreInitialCompression();
            if (session.isClosed()) {
                return PacketSignal.HANDLED;
            }
        }
        return super.handlePacket(packet);
    }

    @Override
    public PacketSignal handle(RequestNetworkSettingsPacket packet) {
        final int protocol = packet.getProtocolVersion();
        if (rejected(protocol)) {
            return PacketSignal.HANDLED;
        }
        if (GameProtocol.getBedrockCodec(protocol) != null || user != null) {
            return super.handle(packet);
        }

        networkSettingsRequested = true;
        startTranslation(protocol);
        packet.setProtocolVersion(GeyserReversion.BRIDGE_GEYSER_CODEC.getProtocolVersion());
        // Geyser selects the bridge codec and answers; the translated upstream restores the client's codec before
        // anything is encoded, so the answer and the compression framing match the real client.
        PacketSignal signal = super.handle(packet);
        ensureClientCodec();
        return signal;
    }

    @Override
    public PacketSignal handle(LoginPacket packet) {
        final int protocol = packet.getProtocolVersion();
        if (user == null) {
            if (rejected(protocol)) {
                return PacketSignal.HANDLED;
            }
            return super.handle(packet); // native client
        }
        if (protocol != clientProtocol) {
            session.disconnect("Bedrock login protocol does not match network settings.");
            return PacketSignal.HANDLED;
        }
        packet.setProtocolVersion(GeyserReversion.BRIDGE_GEYSER_CODEC.getProtocolVersion());
        PacketSignal signal = super.handle(packet);
        ensureClientCodec();
        wrapGameHandler();
        return signal;
    }

    @Override
    public PacketSignal handle(ClientToServerHandshakePacket packet) {
        PacketSignal signal = super.handle(packet);
        wrapGameHandler();
        return signal;
    }

    private void startTranslation(int protocol) {
        this.clientProtocol = protocol;
        BedrockServerSession upstream = session.getUpstream().getSession();
        upstream.setCodec(DuplicatedProtocolInfo.getPacketCodec(protocol));
        this.user = new GeyserTranslatedUser(protocol, GeyserReversion.BRIDGE_GEYSER_CODEC.getProtocolVersion(), session);
        GeyserUtil.hook(session, user);
    }

    /** Re-applies the client's codec if Geyser selected the bridge codec on the wire. */
    private void ensureClientCodec() {
        if (user == null || session.getUpstream().isClosed()) {
            return;
        }
        BedrockServerSession upstream = session.getUpstream().getSession();
        if (upstream.getCodec() != user.getCloudburstClientCodec()) {
            upstream.setCodec(user.getCloudburstClientCodec());
        }
    }

    /** Pre-1.19.30 clients keep the compression their RakNet version starts with. */
    private void restoreInitialCompression() {
        if (session.getUpstream().isClosed()) {
            return;
        }
        BedrockServerSession upstream = session.getUpstream().getSession();
        Channel channel = upstream.getPeer().getChannel();
        Integer rakVersion = channel.config().getOption(RakChannelOption.RAK_PROTOCOL_VERSION);
        if (rakVersion != null) {
            // Not BedrockPeer#setCompression: it derives the algorithm-prefix flag from the current (bridge) codec,
            // while clients before 1.19.30 never prefix compressed batches.
            CompressionCodec initial = new CompressionCodec(BedrockChannelInitializer.getCompression(
                    PacketCompressionAlgorithm.ZLIB, rakVersion, true), false);
            if (channel.pipeline().get(CompressionCodec.NAME) != null) {
                channel.pipeline().replace(CompressionCodec.NAME, CompressionCodec.NAME, initial);
            }
        }
    }

    /** Puts the translation in front of the handler Geyser switched to after login, once. */
    private void wrapGameHandler() {
        if (user != null) {
            TranslatingPacketHandler.wrap(session, user);
        }
    }

    /** Applies the extension's protocol policy; disconnects and returns true for refused clients. */
    private boolean rejected(int protocolVersion) {
        int minProtocol = GeyserReversion.CONFIG.minProtocolId();
        if (GeyserReversion.INJECTION_FAILED) {
            minProtocol = Math.max(Bedrock_v575.CODEC.getProtocolVersion(), minProtocol);
        }

        if (minProtocol != -1 && protocolVersion < minProtocol) {
            BedrockCodec codec = DuplicatedProtocolInfo.getPacketCodec(minProtocol);
            if (codec == null) {
                codec = GameProtocol.getBedrockCodec(minProtocol);
            }
            String version = codec != null ? codec.getMinecraftVersion() : String.valueOf(minProtocol);
            return disconnect(protocolVersion, GeyserReversion.CONFIG.minProtocolKick().replace("%version%", version));
        }

        List<Integer> blocked = GeyserReversion.CONFIG.blockProtocols();
        if (blocked != null && blocked.contains(protocolVersion)) {
            return disconnect(protocolVersion, GeyserReversion.CONFIG.blockedProtocolKick());
        }

        if (GameProtocol.getBedrockCodec(protocolVersion) != null) {
            return false;
        }
        if (!GeyserReversion.isTranslationReady()
                || !DuplicatedProtocolInfo.isTranslatableClient(protocolVersion)
                || ProtocolInfo.getPacketCodec(protocolVersion) == null) {
            if (protocolVersion > GameProtocol.DEFAULT_BEDROCK_PROTOCOL) {
                return false; // newer than Geyser: let Geyser give its "outdated server" answer
            }
            return disconnect(protocolVersion, GeyserReversion.CONFIG.versionNotSupportedKick());
        }
        return false;
    }

    private boolean disconnect(int protocolVersion, String reason) {
        session.getUpstream().getSession().setCodec(BedrockCompat.disconnectCompat(protocolVersion));
        session.disconnect(reason);
        return true;
    }

    /** Whether the session's current handler is one this extension already controls. */
    static boolean isOwn(BedrockPacketHandler handler) {
        return handler instanceof TranslatorLoginHandler || handler instanceof TranslatingPacketHandler;
    }
}
