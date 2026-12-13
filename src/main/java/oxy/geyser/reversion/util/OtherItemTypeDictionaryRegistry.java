package oxy.geyser.reversion.util;

import com.github.blackjack200.ouranos.converter.ItemTypeDictionary;
import com.github.blackjack200.ouranos.data.ItemTypeInfo;
import org.cloudburstmc.protocol.bedrock.data.definitions.ItemDefinition;
import org.cloudburstmc.protocol.bedrock.data.definitions.SimpleItemDefinition;
import org.cloudburstmc.protocol.bedrock.data.inventory.ItemVersion;
import org.cloudburstmc.protocol.common.DefinitionRegistry;

import java.util.function.Supplier;

/** Client-side item registry: vanilla items from the client's dictionary, custom items from the session. */
public class OtherItemTypeDictionaryRegistry implements DefinitionRegistry<ItemDefinition> {
    private final DefinitionRegistry<ItemDefinition> registry;
    private final int protocol;

    public OtherItemTypeDictionaryRegistry(DefinitionRegistry<ItemDefinition> registry, int protocol) {
        this.protocol = protocol;
        this.registry = registry;
    }

    @Override
    public ItemDefinition getDefinition(int runtimeId) {
        String itemId = ItemTypeDictionary.getInstance(this.protocol).fromIntId(runtimeId);
        return resolve(itemId, () -> this.registry.getDefinition(runtimeId));
    }

    /** Bedrock 26.40+ resolves recipe ingredients by name. */
    @Override
    public ItemDefinition getDefinition(String identifier) {
        return resolve(identifier, () -> {
            try {
                return this.registry.getDefinition(identifier);
            } catch (UnsupportedOperationException ignored) {
                return null;
            }
        });
    }

    private ItemDefinition resolve(String itemId, Supplier<ItemDefinition> fallback) {
        ItemTypeInfo itemInfo = itemId == null ? null : ItemTypeDictionary.getInstance(this.protocol).getEntries().get(itemId);
        return itemInfo == null ? fallback.get() :
                new SimpleItemDefinition(itemId, itemInfo.runtime_id(),
                        itemInfo.getVersion() == null ? ItemVersion.NONE : ItemVersion.from(itemInfo.getVersion().ordinal()),
                        itemInfo.component_based(), itemInfo.getComponentNbt());
    }

    @Override
    public boolean isRegistered(ItemDefinition definition) {
        return this.registry.isRegistered(definition) || ItemTypeDictionary.getInstance(this.protocol).fromStringId(definition.getIdentifier()) != null;
    }
}
