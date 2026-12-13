/*
 * GeyserReversion Ouranos compatibility changes by siberanka, 2026-12-13.
 * SPDX-License-Identifier: AGPL-3.0-only
 * Original Ouranos authors: Blackjack200, oryxel1 and contributors.
 */
package com.github.blackjack200.ouranos.utils;

import com.github.blackjack200.ouranos.converter.ItemTypeDictionary;
import com.github.blackjack200.ouranos.data.ItemTypeInfo;
import org.cloudburstmc.protocol.bedrock.data.definitions.ItemDefinition;
import org.cloudburstmc.protocol.common.DefinitionRegistry;

public class ItemTypeDictionaryRegistry implements DefinitionRegistry<ItemDefinition> {
    private final DefinitionRegistry<ItemDefinition> registry;
    private final int protocol;

    public ItemTypeDictionaryRegistry(final DefinitionRegistry<ItemDefinition> registry, int protocol) {
        this.protocol = protocol;
        this.registry = registry;
    }

    @Override
    public ItemDefinition getDefinition(int runtimeId) {
        final ItemTypeDictionary.InnerEntry entry = ItemTypeDictionary.getInstance(this.protocol);
        return this.resolve(entry.fromIntId(runtimeId), () -> this.registry.getDefinition(runtimeId));
    }

    /** Bedrock 26.40+ resolves recipe ingredients by name; custom items fall back to the session registry. */
    @Override
    public ItemDefinition getDefinition(String identifier) {
        return this.resolve(identifier, () -> {
            try {
                return this.registry.getDefinition(identifier);
            } catch (UnsupportedOperationException ignored) {
                return null;
            }
        });
    }

    private ItemDefinition resolve(String itemId, java.util.function.Supplier<ItemDefinition> fallback) {
        final ItemTypeInfo itemInfo = itemId == null ? null : ItemTypeDictionary.getInstance(this.protocol).getEntries().get(itemId);
        // Fallback to the registry that from the ItemComponentPacket/StartGamePacket and also add support for custom item...
        if (itemInfo == null) {
            return fallback.get();
        }

        return new SimpleVersionedItemDefinition(itemId, itemInfo.runtime_id(), itemInfo.getVersion(), itemInfo.component_based(), itemInfo.getComponentNbt());
    }

    @Override
    public boolean isRegistered(ItemDefinition definition) {
        return this.registry.isRegistered(definition) || ItemTypeDictionary.getInstance(this.protocol).fromStringId(definition.getIdentifier()) != null;
    }
}
