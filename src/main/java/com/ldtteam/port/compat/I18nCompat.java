package com.ldtteam.port.compat;

import net.minecraft.locale.Language;

/** PORT26.2: I18n.exists was removed; Language#has is the equivalent. */
public final class I18nCompat
{
    private I18nCompat() {}

    public static boolean exists(final String key)
    {
        return Language.getInstance().has(key);
    }
}
