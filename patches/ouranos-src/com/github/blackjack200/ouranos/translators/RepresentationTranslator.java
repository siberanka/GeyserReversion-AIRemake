/*
 * GeyserReversion Ouranos compatibility changes by siberanka, 2026-12-13.
 * SPDX-License-Identifier: AGPL-3.0-only
 * Original Ouranos authors: Blackjack200, oryxel1 and contributors.
 */
package com.github.blackjack200.ouranos.translators;

import com.github.blackjack200.ouranos.base.ProtocolToProtocol;
import org.cloudburstmc.protocol.bedrock.data.ScoreInfo;
import org.cloudburstmc.protocol.bedrock.packet.PlayerListPacket;
import org.cloudburstmc.protocol.bedrock.packet.PlayerSkinPacket;
import org.cloudburstmc.protocol.bedrock.packet.SetScorePacket;

import java.util.ArrayList;
import java.util.List;

/**
 * Bedrock 26.40 (protocol 2168) moved some packet-level fields into the packet's entries. A packet decoded from a
 * 26.40+ bridge only carries the new representation, so the old one is rebuilt for clients before 26.40.
 */
public class RepresentationTranslator extends ProtocolToProtocol {
    static final int ENTRY_LEVEL_FIELDS = 2168;

    @Override
    protected void registerProtocol() {
        this.registerClientbound(PlayerListPacket.class, wrapped -> {
            final PlayerListPacket packet = (PlayerListPacket) wrapped.getPacket();
            if (wrapped.getOutput() >= ENTRY_LEVEL_FIELDS) {
                if (packet.getAction() != null) {
                    packet.getEntries().forEach(entry -> {
                        if (entry.getAction() == null) entry.setAction(packet.getAction());
                    });
                }
                return;
            }
            PlayerListPacket.Action action = packet.getAction();
            if (action == null) {
                action = packet.getEntries().stream().map(PlayerListPacket.Entry::getAction)
                        .filter(java.util.Objects::nonNull).findFirst().orElse(PlayerListPacket.Action.ADD);
            }
            final PlayerListPacket.Action shared = action;
            // The old format has one action per packet; Geyser batches entries by action.
            packet.getEntries().removeIf(entry -> entry.getAction() != null && entry.getAction() != shared);
            packet.setAction(shared);
            for (PlayerListPacket.Entry entry : packet.getEntries()) {
                entry.setAction(shared);
                if (entry.getSkin() != null) {
                    entry.setTrustedSkin(entry.getSkin().isTrusted());
                }
            }
            if (packet.getEntries().isEmpty()) {
                wrapped.cancel();
            }
        });

        this.registerClientbound(SetScorePacket.class, wrapped -> {
            final SetScorePacket packet = (SetScorePacket) wrapped.getPacket();
            if (wrapped.getOutput() >= ENTRY_LEVEL_FIELDS || packet.getAction() != null) {
                return;
            }
            final List<ScoreInfo> removals = new ArrayList<>();
            final List<ScoreInfo> updates = new ArrayList<>();
            for (ScoreInfo info : packet.getInfos()) {
                if (info.getType() == ScoreInfo.ScorerType.INVALID) {
                    removals.add(new ScoreInfo(info.getScoreboardId(),
                            info.getObjectiveId() == null ? "" : info.getObjectiveId(), info.getScore()));
                } else {
                    updates.add(info);
                }
            }
            if (!removals.isEmpty() && !updates.isEmpty()) {
                // The old format cannot mix both in one packet: send the removals first.
                final SetScorePacket removal = new SetScorePacket();
                removal.setAction(SetScorePacket.Action.REMOVE);
                removal.getInfos().addAll(removals);
                wrapped.session().sendUpstreamPacket(removal);
                removals.clear();
            }
            packet.getInfos().clear();
            if (updates.isEmpty()) {
                packet.setAction(SetScorePacket.Action.REMOVE);
                packet.getInfos().addAll(removals);
            } else {
                packet.setAction(SetScorePacket.Action.SET);
                packet.getInfos().addAll(updates);
            }
        });

        this.registerClientbound(PlayerSkinPacket.class, wrapped -> {
            final PlayerSkinPacket packet = (PlayerSkinPacket) wrapped.getPacket();
            if (wrapped.getOutput() < ENTRY_LEVEL_FIELDS && packet.getSkin() != null) {
                packet.setTrustedSkin(packet.getSkin().isTrusted());
            }
        });
    }
}
