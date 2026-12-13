package oxy.geyser.reversion.util;

import org.geysermc.geyser.session.GeyserSession;
import org.geysermc.geyser.session.UpstreamSession;
import oxy.geyser.reversion.GeyserReversion;
import oxy.geyser.reversion.handler.TranslatorSendListener;
import oxy.geyser.reversion.session.GeyserTranslatedUser;

import java.lang.reflect.Field;

/** Installs the translating upstream for a legacy session. */
public final class GeyserUtil {
    private static final Field UPSTREAM = findUpstreamField();

    private GeyserUtil() { }

    public static void hook(final GeyserSession session, final GeyserTranslatedUser user) {
        try {
            if (UPSTREAM == null) {
                throw new IllegalStateException("GeyserSession has no UpstreamSession field");
            }
            UpstreamSession current = (UpstreamSession) UPSTREAM.get(session);
            if (current instanceof TranslatorSendListener) {
                return;
            }
            UPSTREAM.set(session, new TranslatorSendListener(user, current.getSession(), current));
        } catch (Throwable e) {
            GeyserReversion.LOGGER.error("Failed to hook a translated Bedrock session; disconnecting it.", e);
            session.disconnect("Failed to hook into cloudburst session!");
        }
    }

    private static Field findUpstreamField() {
        for (Field field : GeyserSession.class.getDeclaredFields()) {
            if (field.getType() == UpstreamSession.class) {
                field.setAccessible(true);
                return field;
            }
        }
        return null;
    }
}
