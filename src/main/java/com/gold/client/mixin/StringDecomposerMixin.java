package com.gold.client.mixin;

import com.gold.client.modules.BetterNameProtect;
import net.minecraft.util.StringDecomposer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Every string Minecraft draws or measures (name tags, tab list, chat, scoreboard...) goes through
 * StringDecomposer.iterateFormatted. Better Name Protect swaps player names in the string right here.
 * require = 0: if a Minecraft update renames the method this simply does nothing (the module warns about it).
 */
@Mixin(StringDecomposer.class)
public abstract class StringDecomposerMixin {
    @ModifyVariable(
        method = "iterateFormatted(Ljava/lang/String;ILnet/minecraft/network/chat/Style;Lnet/minecraft/network/chat/Style;Lnet/minecraft/util/FormattedCharSink;)Z",
        at = @At("HEAD"), argsOnly = true, require = 0)
    private static String gold$protectNames(String text) {
        return BetterNameProtect.apply(text);
    }
}
