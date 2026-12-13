package oxy.geyser.reversion.util;

import org.cloudburstmc.protocol.bedrock.codec.BedrockCodec;
import java.util.Collection;
import java.util.Comparator;
import java.util.function.IntPredicate;

/**
 * Chooses the Bedrock protocol that translated (legacy) clients are presented to Geyser as.
 * <p>
 * The bridge must be a genuine codec known to both shaded protocol catalogs and still served natively by the
 * installed Geyser. The <em>lowest</em> such protocol is used: it is the closest to the legacy clients, so Geyser
 * enables the fewest features they cannot represent, and when Geyser drops its oldest protocol the bridge moves
 * up automatically on the next start. Nothing is ever aliased: without a shared codec the extension refuses to run.
 */
public final class BridgeCodecSelector {
    private BridgeCodecSelector() { }

    public static BedrockCodec select(Collection<BedrockCodec> codecs, IntPredicate geyserSupports) {
        return select(codecs, geyserSupports, protocol -> true);
    }

    public static BedrockCodec select(Collection<BedrockCodec> codecs, IntPredicate geyserSupports,
                                      IntPredicate translatorSupports) {
        return codecs.stream()
                .filter(codec -> geyserSupports.test(codec.getProtocolVersion()))
                .filter(codec -> translatorSupports.test(codec.getProtocolVersion()))
                .min(Comparator.comparingInt(BedrockCodec::getProtocolVersion))
                .orElseThrow(() -> new IllegalStateException("No shared Bedrock bridge codec. "
                        + "Refusing to alias incompatible block/item mappings. Update GeyserReversion."));
    }
}
