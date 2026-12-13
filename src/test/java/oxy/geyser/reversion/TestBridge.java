package oxy.geyser.reversion;

import com.github.blackjack200.ouranos.ProtocolInfo;
import org.geysermc.geyser.network.bedrock.GameProtocol;
import oxy.geyser.reversion.util.BridgeCodecSelector;

/** The bridge protocol the extension selects for the Geyser build on the test classpath. */
final class TestBridge {
    static final int PROTOCOL = BridgeCodecSelector.select(DuplicatedProtocolInfo.getPacketCodecs(),
            protocol -> GameProtocol.getBedrockCodec(protocol) != null,
            protocol -> ProtocolInfo.getPacketCodec(protocol) != null).getProtocolVersion();

    private TestBridge() { }
}
