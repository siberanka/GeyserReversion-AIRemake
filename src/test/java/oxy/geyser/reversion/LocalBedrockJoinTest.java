package oxy.geyser.reversion;

import io.netty.bootstrap.Bootstrap;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.channel.socket.nio.NioDatagramChannel;
import org.cloudburstmc.math.vector.Vector2f;
import org.cloudburstmc.math.vector.Vector3f;
import org.cloudburstmc.netty.channel.raknet.RakChannelFactory;
import org.cloudburstmc.netty.channel.raknet.config.RakChannelOption;
import org.cloudburstmc.protocol.bedrock.BedrockClientSession;
import org.cloudburstmc.protocol.bedrock.codec.BedrockCodec;
import org.cloudburstmc.protocol.bedrock.data.*;
import org.cloudburstmc.protocol.bedrock.data.auth.AuthType;
import org.cloudburstmc.protocol.bedrock.data.auth.CertificateChainPayload;
import org.cloudburstmc.protocol.bedrock.data.definitions.BlockDefinition;
import org.cloudburstmc.protocol.bedrock.data.definitions.ItemDefinition;
import org.cloudburstmc.protocol.bedrock.data.definitions.SimpleItemDefinition;
import org.cloudburstmc.protocol.bedrock.netty.initializer.BedrockClientInitializer;
import org.cloudburstmc.protocol.bedrock.packet.*;
import org.cloudburstmc.protocol.bedrock.util.EncryptionUtils;
import org.cloudburstmc.protocol.common.DefinitionRegistry;
import org.cloudburstmc.protocol.common.PacketSignal;
import org.cloudburstmc.protocol.common.SimpleDefinitionRegistry;
import org.geysermc.geyser.network.bedrock.GameProtocol;
import org.jose4j.json.JsonUtil;
import org.jose4j.jws.JsonWebSignature;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.net.InetSocketAddress;
import java.security.KeyPair;
import java.security.interfaces.ECPublicKey;
import java.util.*;
import java.util.concurrent.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Real loopback join through a running proxy stack (Geyser + this extension + Java backend), with self-signed,
 * throw-away identities: no player credentials are used. Requires Geyser's
 * {@code advanced.bedrock.validate-bedrock-login: false}. Every protocol must log in, pass resource packs, receive and
 * decode START_GAME, item/creative/crafting data and chunks, spawn, move, and stay connected.
 */
@EnabledIfSystemProperty(named = "reversion.join.port", matches = "[0-9]+")
class LocalBedrockJoinTest {
    private static final long STAY_CONNECTED_MS = Long.getLong("reversion.join.stayMillis", 4000);

    static Stream<BedrockCodec> codecs() {
        String requested = System.getProperty("reversion.join.protocols", "");
        Map<Integer, BedrockCodec> all = new TreeMap<>();
        DuplicatedProtocolInfo.getPacketCodecs().forEach(c -> all.put(c.getProtocolVersion(), c));
        // Geyser's own codecs reject clientbound packets as client input, so play the client with plain codecs.
        GameProtocol.SUPPORTED_BEDROCK_PROTOCOLS.forEach(p -> all.putIfAbsent(p, GameProtocol.getBedrockCodec(p)));
        if (!requested.isBlank()) {
            Set<Integer> wanted = Arrays.stream(requested.split(",")).map(String::trim).map(Integer::parseInt)
                    .collect(Collectors.toSet());
            all.keySet().retainAll(wanted);
        } else {
            all.keySet().removeIf(p -> !DuplicatedProtocolInfo.isTranslatableClient(p)
                    && GameProtocol.getBedrockCodec(p) == null);
        }
        return all.values().stream();
    }

    @TestFactory
    Stream<DynamicTest> everyProtocolJoinsPlaysAndStays() {
        return codecs().map(codec -> DynamicTest.dynamicTest("join " + codec.getMinecraftVersion()
                + " (" + codec.getProtocolVersion() + ")", () -> new Join(codec).run()));
    }

    static final class Join {
        final BedrockCodec codec;
        final int protocol;
        final String name;
        final KeyPair keys = EncryptionUtils.createKeyPair();
        final CompletableFuture<Void> spawned = new CompletableFuture<>();
        final CompletableFuture<String> disconnected = new CompletableFuture<>();
        final Map<String, Integer> received = new ConcurrentHashMap<>();
        final List<Throwable> errors = new CopyOnWriteArrayList<>();
        volatile BedrockClientSession session;
        volatile long runtimeId;
        volatile Vector3f position = Vector3f.ZERO;

        Join(BedrockCodec codec) {
            this.codec = codec;
            this.protocol = codec.getProtocolVersion();
            this.name = "rv" + protocol + "_" + Integer.toHexString(ThreadLocalRandom.current().nextInt(0x1000));
        }

        void run() throws Exception {
            var group = new NioEventLoopGroup(1);
            Channel channel = null;
            var ready = new CompletableFuture<BedrockClientSession>();
            try {
                channel = new Bootstrap().group(group)
                        .channelFactory(RakChannelFactory.client(NioDatagramChannel.class))
                        .option(RakChannelOption.RAK_PROTOCOL_VERSION, codec.getRaknetProtocolVersion())
                        .handler(new BedrockClientInitializer() {
                            @Override
                            protected void postInitChannel(Channel ch) throws Exception {
                                super.postInitChannel(ch);
                                ch.pipeline().addLast("error-recorder", new ChannelInboundHandlerAdapter() {
                                    @Override
                                    public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) {
                                        errors.add(cause);
                                    }
                                });
                            }

                            @Override
                            public void initSession(BedrockClientSession s) {
                                s.setCodec(codec);
                                s.getPeer().getCodecHelper().setBlockDefinitions(PERMISSIVE_BLOCKS);
                                // A vanilla client accepts registries of any size (custom items, blocks).
                                s.getPeer().getCodecHelper().setEncodingSettings(oxy.geyser.reversion.util.CodecUtil.INTERNAL);
                                s.setPacketHandler(new Handler());
                                ready.complete(s);
                            }
                        })
                        .connect(new InetSocketAddress(System.getProperty("reversion.join.host", "127.0.0.1"),
                                Integer.getInteger("reversion.join.port")))
                        .sync().channel();
                session = ready.get(10, TimeUnit.SECONDS);
                if (protocol >= 554) {
                    var request = new RequestNetworkSettingsPacket();
                    request.setProtocolVersion(protocol);
                    session.sendPacketImmediately(request);
                } else {
                    sendLogin();
                }

                try {
                    spawned.get(60, TimeUnit.SECONDS);
                } catch (TimeoutException e) {
                    fail("No spawn within 60 s; received " + received + "; disconnect "
                            + disconnected.getNow("none") + "; errors " + errors);
                }
                assertFalse(disconnected.isDone(), () -> "Disconnected: " + disconnected.getNow(""));

                long until = System.currentTimeMillis() + STAY_CONNECTED_MS;
                int tick = 0;
                while (System.currentTimeMillis() < until && !disconnected.isDone()) {
                    move(tick++);
                    Thread.sleep(50);
                }
                assertFalse(disconnected.isDone(), () -> "Disconnected after spawn: " + disconnected.getNow("")
                        + "; received " + received);
                assertTrue(errors.isEmpty(), () -> "Client could not decode translated packets: " + rootCauses(errors));
                for (String required : new String[]{"StartGamePacket", "PlayStatusPacket", "LevelChunkPacket"}) {
                    assertTrue(received.containsKey(required), () -> "Missing " + required + "; received " + received);
                }
                assertTrue(received.containsKey("CreativeContentPacket") || protocol < 407,
                        () -> "Missing creative contents; received " + received);
                System.out.println("[join] " + protocol + " OK packets=" + received.values().stream().mapToInt(i -> i).sum()
                        + " types=" + received.size());
            } finally {
                if (session != null && session.isConnected()) {
                    session.disconnect();
                }
                if (channel != null) {
                    channel.close().syncUninterruptibly();
                }
                group.shutdownGracefully(0, 1, TimeUnit.SECONDS).syncUninterruptibly();
            }
        }

        void move(int tick) {
            if (protocol >= 419) {
                var input = new PlayerAuthInputPacket();
                input.setPosition(position);
                input.setRotation(Vector3f.ZERO);
                input.setMotion(Vector2f.ZERO);
                input.setDelta(Vector3f.ZERO);
                input.setTick(tick);
                input.setInputMode(InputMode.MOUSE);
                input.setPlayMode(ClientPlayMode.NORMAL);
                input.setInputInteractionModel(InputInteractionModel.CROSSHAIR);
                input.setVrGazeDirection(Vector3f.ZERO);
                input.setInteractRotation(Vector2f.ZERO);
                input.setAnalogMoveVector(Vector2f.ZERO);
                input.setCameraOrientation(Vector3f.ZERO);
                input.setRawMoveVector(Vector2f.ZERO);
                session.sendPacket(input);
            } else {
                var move = new MovePlayerPacket();
                move.setRuntimeEntityId(runtimeId);
                move.setPosition(position);
                move.setRotation(Vector3f.ZERO);
                move.setMode(MovePlayerPacket.Mode.NORMAL);
                session.sendPacket(move);
            }
        }

        void sendLogin() throws Exception {
            String publicKey = Base64.getEncoder().encodeToString(keys.getPublic().getEncoded());
            long now = System.currentTimeMillis() / 1000;
            Map<String, Object> extra = new LinkedHashMap<>();
            extra.put("displayName", name);
            extra.put("identity", UUID.nameUUIDFromBytes(name.getBytes()).toString());
            extra.put("XUID", Long.toString(2535400000000000L + Math.abs(name.hashCode() % 100000000L)));
            extra.put("titleId", "896928775");
            Map<String, Object> identity = new LinkedHashMap<>();
            identity.put("extraData", extra);
            identity.put("identityPublicKey", publicKey);
            identity.put("nbf", now - 60);
            identity.put("iat", now);
            identity.put("exp", now + 3600);
            String chain = sign(JsonUtil.toJson(identity), publicKey);

            String clientData = sign(JsonUtil.toJson(clientData()), publicKey);
            var login = new LoginPacket();
            login.setProtocolVersion(protocol);
            login.setAuthPayload(new CertificateChainPayload(List.of(chain), AuthType.SELF_SIGNED));
            login.setClientJwt(clientData);
            session.sendPacketImmediately(login);
        }

        Map<String, Object> clientData() {
            Map<String, Object> data = new LinkedHashMap<>();
            byte[] skin = new byte[64 * 64 * 4];
            Arrays.fill(skin, (byte) 0x7f);
            data.put("GameVersion", codec.getMinecraftVersion());
            data.put("ServerAddress", "127.0.0.1:19132");
            data.put("ThirdPartyName", name);
            data.put("LanguageCode", "en_US");
            data.put("SkinId", "Standard_Custom");
            data.put("SkinData", Base64.getEncoder().encodeToString(skin));
            data.put("SkinImageWidth", 64);
            data.put("SkinImageHeight", 64);
            data.put("SkinResourcePatch", Base64.getEncoder().encodeToString(
                    "{\"geometry\":{\"default\":\"geometry.humanoid.custom\"}}".getBytes()));
            data.put("SkinGeometryData", "");
            data.put("SkinAnimationData", "");
            data.put("CapeId", "");
            data.put("CapeData", "");
            data.put("CapeImageWidth", 0);
            data.put("CapeImageHeight", 0);
            data.put("CapeOnClassicSkin", false);
            data.put("PersonaSkin", false);
            data.put("PremiumSkin", false);
            data.put("ArmSize", "wide");
            data.put("SkinColor", "#0");
            data.put("DeviceId", UUID.randomUUID().toString());
            data.put("DeviceModel", "GeyserReversion test client");
            data.put("DeviceOS", 7);
            data.put("UIProfile", 0);
            data.put("GuiScale", 0);
            data.put("CurrentInputMode", 1);
            data.put("DefaultInputMode", 1);
            data.put("PlatformOnlineId", "");
            data.put("PlatformOfflineId", "");
            data.put("SelfSignedId", UUID.randomUUID().toString());
            data.put("ClientRandomId", ThreadLocalRandom.current().nextLong());
            data.put("ThirdPartyNameOnly", false);
            data.put("PlayFabId", "");
            data.put("AnimatedImageData", List.of());
            data.put("PersonaPieces", List.of());
            data.put("PieceTintColors", List.of());
            return data;
        }

        String sign(String payload, String publicKey) throws Exception {
            var jws = new JsonWebSignature();
            jws.setAlgorithmHeaderValue(EncryptionUtils.ALGORITHM_TYPE);
            jws.setHeader("x5u", publicKey);
            jws.setPayload(payload);
            jws.setKey(keys.getPrivate());
            return jws.getCompactSerialization();
        }

        void count(BedrockPacket packet) {
            received.merge(packet.getClass().getSimpleName(), 1, Integer::sum);
        }

        final class Handler implements BedrockPacketHandler {
            @Override
            public PacketSignal handlePacket(BedrockPacket packet) {
                count(packet);
                return BedrockPacketHandler.super.handlePacket(packet);
            }

            @Override
            public PacketSignal handle(NetworkSettingsPacket packet) {
                if (protocol < 554) {
                    errors.add(new AssertionError("NetworkSettings sent to a client that never requested it"));
                    return PacketSignal.HANDLED;
                }
                session.getPeer().setCompression(packet.getCompressionAlgorithm());
                try {
                    sendLogin();
                } catch (Exception e) {
                    errors.add(e);
                }
                return PacketSignal.HANDLED;
            }

            @Override
            public PacketSignal handle(ServerToClientHandshakePacket packet) {
                try {
                    var jws = new JsonWebSignature();
                    jws.setCompactSerialization(packet.getJwt());
                    ECPublicKey serverKey = EncryptionUtils.parseKey(jws.getHeader("x5u"));
                    Map<String, Object> claims = JsonUtil.parseJson(jws.getUnverifiedPayload());
                    byte[] salt = Base64.getDecoder().decode((String) claims.get("salt"));
                    session.enableEncryption(EncryptionUtils.getSecretKey(keys.getPrivate(), serverKey, salt));
                    session.sendPacketImmediately(new ClientToServerHandshakePacket());
                } catch (Exception e) {
                    errors.add(e);
                }
                return PacketSignal.HANDLED;
            }

            @Override
            public PacketSignal handle(ResourcePacksInfoPacket packet) {
                var response = new ResourcePackClientResponsePacket();
                response.setStatus(ResourcePackClientResponsePacket.Status.HAVE_ALL_PACKS);
                session.sendPacket(response);
                return PacketSignal.HANDLED;
            }

            @Override
            public PacketSignal handle(ResourcePackStackPacket packet) {
                var response = new ResourcePackClientResponsePacket();
                response.setStatus(ResourcePackClientResponsePacket.Status.COMPLETED);
                session.sendPacket(response);
                return PacketSignal.HANDLED;
            }

            @Override
            public PacketSignal handle(StartGamePacket packet) {
                runtimeId = packet.getRuntimeEntityId();
                position = packet.getPlayerPosition();
                if (!packet.getItemDefinitions().isEmpty()) {
                    useItems(packet.getItemDefinitions());
                }
                return PacketSignal.HANDLED;
            }

            @Override
            public PacketSignal handle(ItemComponentPacket packet) {
                // From 1.21.60 (776) the item registry moved from StartGame into this packet.
                if (protocol >= 776 && !packet.getItems().isEmpty()) {
                    useItems(packet.getItems());
                }
                return PacketSignal.HANDLED;
            }

            @Override
            public PacketSignal handle(PlayStatusPacket packet) {
                if (packet.getStatus() == PlayStatusPacket.Status.PLAYER_SPAWN) {
                    var initialized = new SetLocalPlayerAsInitializedPacket();
                    initialized.setRuntimeEntityId(runtimeId);
                    session.sendPacket(initialized);
                    spawned.complete(null);
                } else if (packet.getStatus() != PlayStatusPacket.Status.LOGIN_SUCCESS) {
                    disconnected.complete("play status " + packet.getStatus());
                }
                return PacketSignal.HANDLED;
            }

            @Override
            public PacketSignal handle(DisconnectPacket packet) {
                disconnected.complete(packet.getKickMessage());
                return PacketSignal.HANDLED;
            }

            @Override
            public void onDisconnect(CharSequence reason) {
                disconnected.complete("transport: " + reason);
            }
        }

        void useItems(List<ItemDefinition> definitions) {
            var builder = SimpleDefinitionRegistry.<ItemDefinition>builder()
                    .add(new SimpleItemDefinition("minecraft:empty", 0, false));
            definitions.stream().filter(d -> d.getRuntimeId() != 0).forEach(builder::add);
            session.getPeer().getCodecHelper().setItemDefinitions(builder.build());
        }
    }

    static final DefinitionRegistry<BlockDefinition> PERMISSIVE_BLOCKS = new DefinitionRegistry<>() {
        @Override public BlockDefinition getDefinition(int runtimeId) { return () -> runtimeId; }
        @Override public boolean isRegistered(BlockDefinition definition) { return true; }
    };


    static List<String> rootCauses(List<Throwable> errors) {
        List<String> causes = new ArrayList<>();
        for (Throwable error : errors) {
            Throwable root = error;
            while (root.getCause() != null && root.getCause() != root) {
                root = root.getCause();
            }
            StackTraceElement at = root.getStackTrace().length > 0 ? root.getStackTrace()[0] : null;
            String text = root + (at == null ? "" : " at " + at);
            if (!causes.contains(text)) {
                causes.add(text);
            }
        }
        return causes;
    }
}
