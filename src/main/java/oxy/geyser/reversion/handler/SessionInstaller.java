package oxy.geyser.reversion.handler;

import org.cloudburstmc.protocol.bedrock.BedrockServerSession;
import org.cloudburstmc.protocol.bedrock.packet.BedrockPacketHandler;
import org.geysermc.geyser.GeyserImpl;
import org.geysermc.geyser.network.bedrock.LoginPacketHandler;
import org.geysermc.geyser.session.GeyserSession;
import oxy.geyser.reversion.GeyserReversion;

import java.lang.reflect.Field;

/** Replaces Geyser's fresh login handler with {@link TranslatorLoginHandler} for a new main-client session. */
public final class SessionInstaller {
    private static final Field SESSION_FIELD = findSessionField();
    private static volatile boolean reportedFailure;

    private SessionInstaller() { }

    public static void install(Object candidate) {
        if (!(candidate instanceof BedrockServerSession bedrockSession) || bedrockSession.isSubClient()) {
            return;
        }
        BedrockPacketHandler handler = bedrockSession.getPacketHandler();
        // Only Geyser's own fresh login handler; never replace a handler another extension installed.
        if (handler == null || handler.getClass() != LoginPacketHandler.class) {
            return;
        }
        try {
            GeyserSession session = (GeyserSession) SESSION_FIELD.get(handler);
            if (session == null) {
                return;
            }
            bedrockSession.setPacketHandler(new TranslatorLoginHandler(GeyserImpl.getInstance(), session));
        } catch (Throwable e) {
            if (!reportedFailure) {
                reportedFailure = true;
                GeyserReversion.LOGGER.error("Could not take over a Bedrock login; it stays native.", e);
            }
        }
    }

    private static Field findSessionField() {
        for (Class<?> type = LoginPacketHandler.class; type != null; type = type.getSuperclass()) {
            for (Field field : type.getDeclaredFields()) {
                if (field.getType() == GeyserSession.class) {
                    field.setAccessible(true);
                    return field;
                }
            }
        }
        throw new IllegalStateException("Geyser's login handler no longer holds its GeyserSession");
    }
}
