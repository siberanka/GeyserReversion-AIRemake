package oxy.geyser.reversion.handler;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import lombok.NonNull;

import org.cloudburstmc.protocol.bedrock.BedrockServerSession;
import org.cloudburstmc.protocol.bedrock.packet.BedrockPacket;
import org.cloudburstmc.protocol.bedrock.packet.ItemComponentPacket;
import org.cloudburstmc.protocol.bedrock.packet.NetworkSettingsPacket;
import org.cloudburstmc.protocol.bedrock.packet.StartGamePacket;
import org.geysermc.geyser.session.UpstreamSession;
import oxy.geyser.reversion.GeyserReversion;
import oxy.geyser.reversion.session.GeyserTranslatedUser;
import oxy.geyser.reversion.util.RegistryUtil;

import java.util.ArrayDeque;
import java.util.Queue;

/**
 * Geyser's upstream for a legacy client: every clientbound packet Geyser writes for the bridge protocol is translated
 * to the client's protocol before it reaches the wire.
 */
public final class TranslatorSendListener extends UpstreamSession {
    /** Bedrock 1.19.30: the first protocol that requests network settings before logging in. */
    private static final int LEGACY_LOGIN_PROTOCOL = 554;
    private final GeyserTranslatedUser user;
    private final UpstreamSession oldSession;
    private Queue<BedrockPacket> postStartGamePackets = new ArrayDeque<>();
    /** Geyser selects the bridge codec during login; until the game starts, re-check the wire codec on each send. */
    private volatile boolean codecSettled;

    public TranslatorSendListener(GeyserTranslatedUser user, BedrockServerSession session, UpstreamSession oldSession) {
        super(session);
        this.oldSession = oldSession;
        this.user = user;
    }

    @Override
    public void disconnect(String reason) {
        this.oldSession.disconnect(reason);
    }

    @Override
    public void sendPacket(@NonNull BedrockPacket packet) {
        final BedrockPacket translated = this.prepare(packet);
        if (translated != null) {
            super.sendPacket(translated);
        }
    }

    @Override
    public void sendPacketImmediately(@NonNull BedrockPacket packet) {
        final BedrockPacket translated = this.prepare(packet);
        if (translated != null) {
            super.sendPacketImmediately(translated);
        }
    }

    /** Geyser's implementation writes queued packets straight to the session, which would bypass translation. */
    @Override
    public synchronized void queuePostStartGamePacket(BedrockPacket packet) {
        if (this.postStartGamePackets == null) {
            this.sendPacket(packet);
            return;
        }
        this.postStartGamePackets.add(packet);
    }

    @Override
    public synchronized void sendPostStartGamePackets() {
        if (this.isClosed() || this.postStartGamePackets == null) {
            return;
        }
        BedrockPacket packet;
        while ((packet = this.postStartGamePackets.poll()) != null) {
            this.sendPacket(packet);
        }
        this.postStartGamePackets = null;
    }

    private BedrockPacket prepare(BedrockPacket packet) {
        if (this.isClosed()) {
            return null;
        }
        if (packet instanceof NetworkSettingsPacket && this.user.getProtocolId() < LEGACY_LOGIN_PROTOCOL) {
            // Geyser answers the synthesized settings request; clients before 1.19.30 never asked for it.
            return null;
        }
        if (!this.codecSettled) {
            this.ensureClientCodec();
            if (packet instanceof StartGamePacket) {
                this.codecSettled = true;
                this.adoptClientRegistries();
            }
        }
        if (packet instanceof ItemComponentPacket components) {
            RegistryUtil.onItemComponent(this.user, components);
        }
        TranslatingPacketHandler.wrap(this.user.getSession(), this.user);
        return this.translate(packet);
    }

    /**
     * Geyser's {@code startGame()} installs its bridge-protocol item and block registries on the wire codec right
     * before StartGame. The wire carries the client's protocol, and translated packets reference the client's
     * definitions, so the client-side registries take their place (otherwise e.g. entity metadata holding a block
     * fails to encode and the session is closed).
     */
    private void adoptClientRegistries() {
        ItemComponentPacket definitions = new ItemComponentPacket();
        if (this.user.getSession() != null && this.user.getSession().getItemMappings() != null) {
            definitions.getItems().addAll(this.user.getSession().getItemMappings().getItemDefinitions().values());
            RegistryUtil.onItemComponent(this.user, definitions);
        }
        this.getCodecHelper().setBlockDefinitions(this.user.getCloudburstClientCodecHelper().getBlockDefinitions());
    }

    private void ensureClientCodec() {
        BedrockServerSession session = this.getSession();
        if (session.getCodec() != this.user.getCloudburstClientCodec()) {
            session.setCodec(this.user.getCloudburstClientCodec());
        }
    }

    private BedrockPacket translate(BedrockPacket packet) {
        final ByteBuf input = Unpooled.buffer(), output = Unpooled.buffer();
        try {
            this.user.encodeServer(packet, input);

            final int oldId = this.user.getCloudburstServerCodec().getPacketDefinition(packet.getClass()).getId();
            final Integer newId = this.user.translateClientbound(input, output, oldId);
            if (newId == null) {
                return null;
            }

            return this.user.decodeClient(output, newId);
        } catch (Exception exception) {
            this.user.getFailures().report(this.user.getSession(), packet, "clientbound", exception);
        } finally {
            input.release();
            output.release();
        }

        return null;
    }

    @Override
    public int getProtocolVersion() {
        return GeyserReversion.BRIDGE_GEYSER_CODEC.getProtocolVersion();
    }
}
