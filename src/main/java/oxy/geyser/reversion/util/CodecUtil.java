package oxy.geyser.reversion.util;

import org.cloudburstmc.protocol.bedrock.codec.BedrockCodec;
import org.cloudburstmc.protocol.bedrock.codec.BedrockCodecHelper;
import org.cloudburstmc.protocol.bedrock.data.EncodingSettings;

public class CodecUtil {
    /**
     * Limits for the in-memory translation helpers. Their input is either written by Geyser itself or was already
     * decoded once by the network codec under its own limits, so list sizes must follow the server's content
     * (thousands of custom items or blocks) rather than the defaults meant for untrusted network input.
     */
    public static final int INTERNAL_MAX_LIST_SIZE = 1 << 20;

    public static final EncodingSettings INTERNAL = EncodingSettings.CLIENT.toBuilder()
            .maxListSize(INTERNAL_MAX_LIST_SIZE)
            .build();

    public static final com.github.blackjack200.ouranos.shaded.protocol.bedrock.data.EncodingSettings INTERNAL_OURANOS =
            com.github.blackjack200.ouranos.shaded.protocol.bedrock.data.EncodingSettings.CLIENT.toBuilder()
                    .maxListSize(INTERNAL_MAX_LIST_SIZE)
                    .build();

    public static BedrockCodec rebuildCodec(BedrockCodec codec) {
        return codec.toBuilder().helper(() -> {
            BedrockCodecHelper helper = codec.createHelper();
            helper.setEncodingSettings(EncodingSettings.SERVER);
            return helper;
        }).build();
    }
}
