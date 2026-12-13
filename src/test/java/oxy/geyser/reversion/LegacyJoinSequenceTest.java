package oxy.geyser.reversion;

import com.github.blackjack200.ouranos.ProtocolInfo;
import com.github.blackjack200.ouranos.converter.ItemTranslator;
import com.github.blackjack200.ouranos.converter.ItemTypeDictionary;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import org.cloudburstmc.math.vector.Vector2f;
import org.cloudburstmc.math.vector.Vector3f;
import org.cloudburstmc.math.vector.Vector3i;
import org.cloudburstmc.nbt.NbtMap;
import org.cloudburstmc.nbt.NbtType;
import org.cloudburstmc.protocol.bedrock.codec.BedrockCodecHelper;
import org.cloudburstmc.protocol.bedrock.data.*;
import org.cloudburstmc.protocol.bedrock.data.definitions.ItemDefinition;
import org.cloudburstmc.protocol.bedrock.data.definitions.SimpleItemDefinition;
import org.cloudburstmc.protocol.bedrock.data.inventory.CreativeItemCategory;
import org.cloudburstmc.protocol.bedrock.data.inventory.CreativeItemData;
import org.cloudburstmc.protocol.bedrock.data.inventory.CreativeItemGroup;
import org.cloudburstmc.protocol.bedrock.data.inventory.ItemData;
import org.cloudburstmc.protocol.bedrock.data.inventory.ItemVersion;
import org.cloudburstmc.protocol.bedrock.packet.*;
import org.cloudburstmc.protocol.common.DefinitionRegistry;
import org.cloudburstmc.protocol.common.SimpleDefinitionRegistry;
import org.cloudburstmc.protocol.common.util.OptionalBoolean;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import oxy.geyser.reversion.session.GeyserTranslatedUser;
import oxy.geyser.reversion.util.RegistryUtil;

import java.util.*;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Replays the first packets Geyser 2.12 sends after login (StartGame, ItemComponent, CreativeContent) for a server
 * with many custom items, custom blocks and custom skulls, through the same encode/translate/decode chain the
 * upstream session uses, and then through the client's wire codec.
 */
class LegacyJoinSequenceTest {
    private static final int CUSTOM_ITEMS = 600;
    private static final int CUSTOM_BLOCKS = 160;
    private static final int CUSTOM_ITEM_RUNTIME_BASE = 30_000;

    static Stream<Integer> legacyClients() {
        return DuplicatedProtocolInfo.getPacketCodecs().stream()
                .map(c -> c.getProtocolVersion())
                .filter(DuplicatedProtocolInfo::isTranslatableClient)
                .filter(p -> p < TestBridge.PROTOCOL)
                .filter(p -> ProtocolInfo.getPacketCodec(p) != null)
                .sorted();
    }

    @TestFactory
    Stream<DynamicTest> customContentServerJoinTranslatesForEveryLegacyClient() {
        return legacyClients().map(protocol -> DynamicTest.dynamicTest("custom-content join " + protocol, () -> {
            var user = new GeyserTranslatedUser(protocol, TestBridge.PROTOCOL, null);
            var bridgeItems = bridgeItemDefinitions();
            var wire = user.getCloudburstClientCodec().createHelper();
            wire.setBlockDefinitions(user.getCloudburstClientCodecHelper().getBlockDefinitions());
            // The vanilla client reads registries of any size; only the read-back side is relaxed here.
            wire.setEncodingSettings(oxy.geyser.reversion.util.CodecUtil.INTERNAL);
            // Geyser's startGame() installs its own (bridge) item registry before StartGame is written.
            wire.setItemDefinitions(SimpleDefinitionRegistry.<ItemDefinition>builder().addAll(bridgeItems).build());

            var start = (StartGamePacket) send(user, wire, startGame());
            if (protocol >= 419) {
                assertEquals(CUSTOM_BLOCKS + 1, start.getBlockProperties().size(), "custom blocks and skull survive");
            }
            if (protocol < 776) {
                assertFalse(start.getItemDefinitions().isEmpty(), "pre-1.21.60 clients receive item definitions in StartGame");
            }

            var components = new ItemComponentPacket();
            components.getItems().addAll(bridgeItems);
            RegistryUtil.onItemComponent(user, components);
            wire.setItemDefinitions(user.getCloudburstClientCodecHelper().getItemDefinitions());
            if (user.getCloudburstClientCodec().getPacketDefinition(ItemComponentPacket.class) != null) {
                var translatedComponents = (ItemComponentPacket) send(user, wire, components);
                assertTrue(translatedComponents.getItems().stream().anyMatch(d -> d.getIdentifier().equals(customId(0))),
                        "custom items keep their component definitions");
                // From 1.21.60 (776) this packet is the client's only item registry, vanilla items included.
                assertEquals(protocol >= 776, translatedComponents.getItems().stream()
                        .anyMatch(d -> d.getIdentifier().equals("minecraft:stone")), "vanilla registry in ItemComponent");
            }

            if (protocol >= 407) {
                // Custom items reach legacy clients as Ouranos polyfills that carry the original identifier back.
                List<ItemData> entries = switch (send(user, wire, creative(bridgeItems))) {
                    case CreativeContentPacket creative -> creative.getContents().stream().map(CreativeItemData::getItem).toList();
                    case InventoryContentPacket inventory -> inventory.getContents();
                    default -> fail("unexpected creative packet");
                };
                assertEquals(CUSTOM_ITEMS + 2, entries.size(), "every creative entry is kept");
                assertTrue(entries.stream().anyMatch(item -> item.getTag() != null
                        && customId(1).equals(item.getTag().getCompound(ItemTranslator.POLYFILL_ITEM_TAG).getString("StringId"))),
                        "custom creative entry keeps its identity");
            }
        }));
    }

    /** Encode as Geyser (bridge), translate with Ouranos, decode as the client and write it on the client's wire. */
    static BedrockPacket send(GeyserTranslatedUser user, BedrockCodecHelper wire, BedrockPacket packet) {
        ByteBuf input = Unpooled.buffer(), output = Unpooled.buffer(), onWire = Unpooled.buffer();
        try {
            user.encodeServer(packet, input);
            int oldId = user.getCloudburstServerCodec().getPacketDefinition(packet.getClass()).getId();
            Integer newId = user.translateClientbound(input, output, oldId);
            assertNotNull(newId, packet.getPacketType() + " was dropped");
            BedrockPacket decoded = user.decodeClient(output, newId);
            assertEquals(0, output.readableBytes(), packet.getPacketType() + " left unread bytes");

            user.getCloudburstClientCodec().tryEncode(wire, onWire, decoded);
            BedrockPacket received = user.getCloudburstClientCodec().tryDecode(wire, onWire, newId);
            assertEquals(0, onWire.readableBytes(), packet.getPacketType() + " wire round trip");
            return received;
        } finally {
            input.release(); output.release(); onWire.release();
        }
    }

    static String customId(int index) {
        return "geyser_custom:reversion_item_" + index;
    }

    static List<ItemDefinition> bridgeItemDefinitions() {
        List<ItemDefinition> items = new ArrayList<>();
        ItemTypeDictionary.getInstance(TestBridge.PROTOCOL).getEntries().forEach((identifier, info) ->
                items.add(new SimpleItemDefinition(identifier, info.runtime_id(), ItemVersion.LEGACY,
                        info.component_based(), info.component_based() ? NbtMap.EMPTY : null)));
        for (int i = 0; i < CUSTOM_ITEMS; i++) {
            String identifier = customId(i);
            NbtMap components = NbtMap.builder()
                    .putCompound("item_properties", NbtMap.builder()
                            .putCompound("minecraft:icon", NbtMap.builder()
                                    .putCompound("textures", NbtMap.builder().putString("default", "reversion_" + i).build()).build())
                            .putInt("max_stack_size", i % 3 == 0 ? 1 : 64)
                            .putBoolean("allow_off_hand", true)
                            .putInt("creative_category", 4)
                            .putString("creative_group", "itemGroup.name.items").build())
                    .putCompound("minecraft:display_name", NbtMap.builder().putString("value", "Item " + i).build())
                    .putCompound("minecraft:durability", NbtMap.builder().putInt("max_durability", 250).build())
                    .build();
            NbtMap data = NbtMap.builder().putString("name", identifier).putInt("id", CUSTOM_ITEM_RUNTIME_BASE + i)
                    .putCompound("components", components).build();
            items.add(new SimpleItemDefinition(identifier, CUSTOM_ITEM_RUNTIME_BASE + i, ItemVersion.DATA_DRIVEN, true, data));
        }
        return items;
    }

    static NbtMap blockProperties(String name, boolean skull) {
        var states = new ArrayList<NbtMap>();
        states.add(NbtMap.builder().putString("name", skull ? "geyser_skull:rotation" : "reversion:facing")
                .putList("enum", NbtType.INT, List.of(0, 1, 2, 3)).build());
        var permutation = NbtMap.builder()
                .putString("condition", "q.block_property('" + (skull ? "geyser_skull:rotation" : "reversion:facing") + "') == 1")
                .putCompound("components", NbtMap.builder()
                        .putCompound("minecraft:transformation", NbtMap.builder()
                                .putInt("RX", 0).putInt("RY", 1).putInt("RZ", 0)
                                .putFloat("SX", 1f).putFloat("SY", 1f).putFloat("SZ", 1f)
                                .putFloat("TX", 0f).putFloat("TY", 0f).putFloat("TZ", 0f).build()).build())
                .build();
        return NbtMap.builder()
                .putCompound("components", NbtMap.builder()
                        .putCompound("minecraft:geometry", NbtMap.builder().putString("identifier", skull ? "geometry.geyser.player_skull" : "minecraft:geometry.full_block").build())
                        .putCompound("minecraft:material_instances", NbtMap.builder()
                                .putCompound("mappings", NbtMap.EMPTY)
                                .putCompound("materials", NbtMap.builder().putCompound("*", NbtMap.builder()
                                        .putString("texture", name.replace(':', '_')).putString("render_method", "opaque").build()).build())
                                .build())
                        .putCompound("minecraft:light_dampening", NbtMap.builder().putByte("lightLevel", (byte) 15).build())
                        .build())
                .putCompound("menu_category", NbtMap.builder().putString("category", "construction").putString("group", "").putBoolean("is_hidden_in_commands", false).build())
                .putInt("molangVersion", 6)
                .putList("permutations", NbtType.COMPOUND, List.of(permutation))
                .putList("properties", NbtType.COMPOUND, states)
                .putCompound("vanilla_block_data", NbtMap.builder().putInt("block_id", 20_000 + Math.abs(name.hashCode() % 1000)).build())
                .build();
    }

    static StartGamePacket startGame() {
        var packet = new StartGamePacket();
        packet.setUniqueEntityId(1); packet.setRuntimeEntityId(1);
        packet.setPlayerGameType(GameType.SURVIVAL);
        packet.setPlayerPosition(Vector3f.from(0, 69, 0)); packet.setRotation(Vector2f.from(1, 1));
        packet.setSeed(-1L); packet.setDimensionId(0); packet.setGeneratorId(1);
        packet.setLevelGameType(GameType.SURVIVAL); packet.setDifficulty(1); packet.setDefaultSpawn(Vector3i.ZERO);
        packet.setAchievementsDisabled(true); packet.setCurrentTick(-1);
        packet.setMultiplayerGame(true); packet.setBroadcastingToLan(true);
        packet.setPlatformBroadcastMode(GamePublishSetting.PUBLIC); packet.setXblBroadcastMode(GamePublishSetting.PUBLIC);
        packet.setCommandsEnabled(true); packet.setTrustingPlayers(true);
        packet.setDefaultPlayerPermission(PlayerPermission.MEMBER); packet.setServerChunkTickRange(4);
        packet.setSpawnBiomeType(SpawnBiomeType.DEFAULT); packet.setCustomBiomeName(""); packet.setEducationProductionId("");
        packet.setForceExperimentalGameplay(OptionalBoolean.empty());
        packet.setLevelId("Reversion"); packet.setLevelName("Reversion");
        packet.setPremiumWorldTemplateId("00000000-0000-0000-0000-000000000000");
        packet.setMultiplayerCorrelationId("");
        for (int i = 0; i < CUSTOM_BLOCKS; i++) {
            String name = "geyser_custom:reversion_block_" + i;
            packet.getBlockProperties().add(new BlockPropertyData(name, blockProperties(name, false)));
        }
        packet.getBlockProperties().add(new BlockPropertyData("geyser_custom:player_skull_0", blockProperties("geyser_custom:player_skull_0", true)));
        packet.setVanillaVersion("*"); packet.setInventoriesServerAuthoritative(true); packet.setServerEngine("");
        packet.setPlayerPropertyData(NbtMap.EMPTY); packet.setWorldTemplateId(UUID.randomUUID());
        packet.setChatRestrictionLevel(ChatRestrictionLevel.NONE);
        packet.setAuthoritativeMovementMode(AuthoritativeMovementMode.SERVER);
        packet.setServerAuthoritativeBlockBreaking(true);
        packet.getExperiments().add(new ExperimentData("data_driven_items", true));
        packet.getExperiments().add(new ExperimentData("upcoming_creator_features", true));
        packet.getExperiments().add(new ExperimentData("experimental_molang_features", true));
        packet.setServerId(""); packet.setWorldId(""); packet.setScenarioId(""); packet.setOwnerId("");
        return packet;
    }

    static CreativeContentPacket creative(List<ItemDefinition> items) {
        var packet = new CreativeContentPacket();
        Map<String, ItemDefinition> byId = new HashMap<>();
        items.forEach(d -> byId.put(d.getIdentifier(), d));
        packet.getGroups().add(new CreativeItemGroup(CreativeItemCategory.CONSTRUCTION, "",
                ItemData.builder().definition(byId.get("minecraft:stone")).count(1).blockDefinition(() -> 1).build()));
        packet.getGroups().add(new CreativeItemGroup(CreativeItemCategory.ITEMS, "itemGroup.name.items",
                ItemData.builder().definition(byId.get(customId(1))).count(1).build()));
        int netId = 1;
        packet.getContents().add(new CreativeItemData(
                ItemData.builder().definition(byId.get("minecraft:stone")).count(1).blockDefinition(() -> 1).build(), netId++, 0));
        packet.getContents().add(new CreativeItemData(
                ItemData.builder().definition(byId.get("minecraft:diamond_sword")).count(1).build(), netId++, 1));
        for (int i = 0; i < CUSTOM_ITEMS; i++) {
            packet.getContents().add(new CreativeItemData(ItemData.builder().definition(byId.get(customId(i))).count(1)
                    .tag(NbtMap.builder().putInt("Damage", 0).build()).build(), netId++, 1));
        }
        return packet;
    }
}
