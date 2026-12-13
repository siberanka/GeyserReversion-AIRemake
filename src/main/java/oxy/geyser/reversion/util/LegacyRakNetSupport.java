package oxy.geyser.reversion.util;

import io.netty.channel.Channel;
import io.netty.channel.ChannelFuture;
import org.cloudburstmc.netty.channel.raknet.config.RakChannelOption;
import org.cloudburstmc.protocol.bedrock.codec.BedrockCodec;
import org.geysermc.geyser.GeyserImpl;
import org.geysermc.geyser.network.RaknetServer;
import oxy.geyser.reversion.DuplicatedProtocolInfo;
import oxy.geyser.reversion.GeyserReversion;

import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.TreeSet;

/**
 * Geyser's RakNet listener only accepts RakNet protocol 11 (Bedrock 1.19.30 and newer). Clients that this extension
 * translates from before 1.19.30 use RakNet 9 or 10, so those versions are added to the running listener. Its
 * configuration is read on every connection request; the listener is not rebound and nothing else changes.
 */
public final class LegacyRakNetSupport {
    private LegacyRakNetSupport() { }

    public static void enable(GeyserImpl geyser) {
        TreeSet<Integer> wanted = new TreeSet<>();
        int minProtocol = GeyserReversion.CONFIG.minProtocolId();
        for (BedrockCodec codec : DuplicatedProtocolInfo.getPacketCodecs()) {
            int protocol = codec.getProtocolVersion();
            boolean allowed = (minProtocol == -1 || protocol >= minProtocol)
                    && (GeyserReversion.CONFIG.blockProtocols() == null || !GeyserReversion.CONFIG.blockProtocols().contains(protocol))
                    && !(GeyserReversion.INJECTION_FAILED && protocol < 575);
            if (allowed && DuplicatedProtocolInfo.isTranslatableClient(protocol)) {
                wanted.add(codec.getRaknetProtocolVersion());
            }
        }
        if (wanted.isEmpty() || wanted.equals(new TreeSet<>(java.util.List.of(11)))) {
            return;
        }

        RaknetServer server = geyser.getGeyserServer();
        if (server == null) {
            return;
        }
        try {
            int widened = 0;
            for (Field field : RaknetServer.class.getDeclaredFields()) {
                if (field.getType() != ChannelFuture[].class) {
                    continue;
                }
                field.setAccessible(true);
                ChannelFuture[] futures = (ChannelFuture[]) field.get(server);
                if (futures == null) {
                    continue;
                }
                for (ChannelFuture future : futures) {
                    Channel channel = future == null ? null : future.channel();
                    if (channel == null || !channel.isOpen()) {
                        continue;
                    }
                    int[] current = channel.config().getOption(RakChannelOption.RAK_SUPPORTED_PROTOCOLS);
                    TreeSet<Integer> merged = new TreeSet<>(wanted);
                    if (current != null) {
                        Arrays.stream(current).forEach(merged::add);
                    } else {
                        continue; // null means "any version" already
                    }
                    channel.config().setOption(RakChannelOption.RAK_SUPPORTED_PROTOCOLS,
                            merged.stream().mapToInt(Integer::intValue).toArray());
                    widened++;
                }
            }
            if (widened > 0) {
                GeyserReversion.LOGGER.info("Accepting RakNet protocol versions " + wanted
                        + " for translated clients older than Bedrock 1.19.30.");
            } else {
                GeyserReversion.LOGGER.warning("Geyser's RakNet listener was not found; Bedrock clients older than "
                        + "1.19.30 will be refused at the RakNet level.");
            }
        } catch (Throwable e) {
            GeyserReversion.LOGGER.warning("Could not accept RakNet versions " + wanted
                    + "; Bedrock clients older than 1.19.30 will be refused at the RakNet level (" + e + ").");
        }
    }
}
