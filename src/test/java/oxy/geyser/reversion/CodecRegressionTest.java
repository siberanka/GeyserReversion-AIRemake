package oxy.geyser.reversion;

import com.github.blackjack200.ouranos.ProtocolInfo;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import org.cloudburstmc.math.vector.Vector3i;
import org.cloudburstmc.protocol.bedrock.codec.BedrockCodec;
import org.cloudburstmc.protocol.bedrock.data.inventory.ContainerType;
import org.cloudburstmc.protocol.bedrock.packet.*;
import org.geysermc.geyser.network.bedrock.GameProtocol;
import org.junit.jupiter.api.*;
import oxy.geyser.reversion.util.BridgeCodecSelector;
import java.util.*;
import java.util.stream.Stream;
import static org.junit.jupiter.api.Assertions.*;

class CodecRegressionTest {
    @TestFactory
    Stream<DynamicTest> helpersAreIsolatedForEveryProtocol() {
        return DuplicatedProtocolInfo.getPacketCodecs().stream().map(codec -> DynamicTest.dynamicTest(
                "helper isolation protocol " + codec.getProtocolVersion(), () -> {
                    assertNotSame(codec.createHelper(), codec.createHelper());
                    var shaded = ProtocolInfo.getPacketCodec(codec.getProtocolVersion());
                    assertNotNull(shaded);
                    assertNotSame(shaded.createHelper(), shaded.createHelper());
                }));
    }

    @Test
    void codecCatalogsAreIdenticalAndHaveNoDuplicateProtocols() {
        var protocols = ProtocolInfo.getPacketCodecs().stream().map(c -> c.getProtocolVersion()).toList();
        assertEquals(protocols.size(), new HashSet<>(protocols).size());
        assertEquals(new HashSet<>(protocols), DuplicatedProtocolInfo.getPacketCodecs().stream()
                .map(BedrockCodec::getProtocolVersion).collect(java.util.stream.Collectors.toSet()));
    }

    @Test
    void bridgeIsTheLowestCodecSharedWithGeyser() {
        var bridge = BridgeCodecSelector.select(DuplicatedProtocolInfo.getPacketCodecs(),
                protocol -> GameProtocol.getBedrockCodec(protocol) != null,
                protocol -> ProtocolInfo.getPacketCodec(protocol) != null);
        assertEquals(2168, bridge.getProtocolVersion());
        assertEquals(TestBridge.PROTOCOL, bridge.getProtocolVersion());
        int lowestNative = GameProtocol.SUPPORTED_BEDROCK_PROTOCOLS.intStream().min().orElseThrow();
        assertEquals(lowestNative, bridge.getProtocolVersion(), "Geyser's oldest protocol must be the bridge");
        assertThrows(IllegalStateException.class, () -> BridgeCodecSelector.select(
                DuplicatedProtocolInfo.getPacketCodecs(), protocol -> false));
        assertThrows(IllegalStateException.class, () -> BridgeCodecSelector.select(List.of(), protocol -> true));
    }

    @Test
    void bridgeMovesUpWhenGeyserDropsItsOldestProtocols() {
        // Simulates a future Geyser that only serves 26.60 and 26.70.
        var bridge = BridgeCodecSelector.select(DuplicatedProtocolInfo.getPacketCodecs(),
                protocol -> protocol == 2225 || protocol == 2259 || protocol == 9999, protocol -> true);
        assertEquals(2225, bridge.getProtocolVersion());
        // A protocol the shaded translator does not know is never chosen.
        var withoutTranslator = BridgeCodecSelector.select(DuplicatedProtocolInfo.getPacketCodecs(),
                protocol -> protocol >= 2168, protocol -> protocol != 2168);
        assertEquals(2169, withoutTranslator.getProtocolVersion());
        // Only unknown protocols: fail closed instead of aliasing.
        assertThrows(IllegalStateException.class, () -> BridgeCodecSelector.select(
                DuplicatedProtocolInfo.getPacketCodecs(), protocol -> protocol > 9000, protocol -> true));
    }

    @Test
    void everyGeyserProtocolHasAGenuineCodecInBothCatalogs() {
        GameProtocol.SUPPORTED_BEDROCK_PROTOCOLS.forEach(protocol -> {
            assertNotNull(DuplicatedProtocolInfo.getPacketCodec(protocol), "extension catalog lacks " + protocol);
            assertNotNull(ProtocolInfo.getPacketCodec(protocol), "Ouranos catalog lacks " + protocol);
        });
    }

    @Test
    void ambiguousBridgeProtocolIsNeverTranslatedAsAClient() {
        assertFalse(DuplicatedProtocolInfo.isTranslatableClient(2168));
        assertTrue(DuplicatedProtocolInfo.isTranslatableClient(1001));
        assertTrue(DuplicatedProtocolInfo.isTranslatableClient(729));
        assertFalse(DuplicatedProtocolInfo.isTranslatableClient(354));
    }

    @TestFactory
    Stream<DynamicTest> chestOpenAndCloseRoundTripForEveryClientCodec() {
        return DuplicatedProtocolInfo.getPacketCodecs().stream().map(codec -> DynamicTest.dynamicTest(
                "chest wire codec protocol " + codec.getProtocolVersion(), () -> {
                    var open = new ContainerOpenPacket();
                    open.setId((byte) 7); open.setType(ContainerType.CONTAINER);
                    open.setBlockPosition(Vector3i.from(5, 65, -12)); open.setUniqueEntityId(-1);
                    var decoded = (ContainerOpenPacket) roundTrip(codec, open);
                    assertEquals(open.getId(), decoded.getId());
                    assertEquals(open.getType(), decoded.getType());
                    assertEquals(open.getBlockPosition(), decoded.getBlockPosition());
                    var close = new ContainerClosePacket(); close.setId((byte) 7); close.setType(ContainerType.CONTAINER);
                    assertEquals(7, ((ContainerClosePacket) roundTrip(codec, close)).getId());
                }));
    }

    static BedrockPacket roundTrip(BedrockCodec codec, BedrockPacket packet) {
        ByteBuf buffer = Unpooled.buffer();
        try {
            var helper = codec.createHelper();
            codec.tryEncode(helper, buffer, packet);
            var decoded = codec.tryDecode(helper, buffer, codec.getPacketDefinition(packet.getClass()).getId());
            assertEquals(0, buffer.readableBytes(), "Decoder must consume the entire payload");
            return decoded;
        } finally { buffer.release(); }
    }
}
