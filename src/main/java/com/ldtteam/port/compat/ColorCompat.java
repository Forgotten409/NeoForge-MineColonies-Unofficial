package com.ldtteam.port.compat;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.TextColor;

/** PORT26.2: ChatFormatting#getColor was removed. */
public final class ColorCompat
{
    private ColorCompat() {}

    public static boolean isColor(final ChatFormatting format)
    {
        return format.ordinal() <= ChatFormatting.WHITE.ordinal();
    }

    public static String name(final ChatFormatting format)
    {
        return format.name().toLowerCase(java.util.Locale.ROOT);
    }

    public static ChatFormatting byName(final String name)
    {
        for (final ChatFormatting f : ChatFormatting.values())
        {
            if (isColor(f) && f.name().equalsIgnoreCase(name))
            {
                return f;
            }
        }
        return null;
    }

    public static int value(final ChatFormatting format)
    {
        final TextColor color = TextColor.fromLegacyFormat(format);
        return color == null ? 0xFFFFFF : color.getValue();
    }
}
