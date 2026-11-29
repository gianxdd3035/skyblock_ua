package ua.kyrylo.skyblockua.mixin.compat;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import ua.kyrylo.skyblockua.Bridge;

/*
 * Компактний таб SkyHanni (Compact Tab List) малює таб сам. Перекладаємо рядок лише там,
 * де він малюється, а не в даних: фільтри SkyHanni (реклама, розпродажі) бачать оригінал.
 */
@Pseudo
@Mixin(targets = "at.hannibal2.skyhanni.features.misc.compacttablist.TabListRenderer")
public class SkyHanniCompactTabMixin {

    @ModifyExpressionValue(
            method = "drawColumns",
            at = @At(value = "INVOKE", target = "Lat/hannibal2/skyhanni/features/misc/compacttablist/TabLine;getComponent()Lnet/minecraft/network/chat/Component;"),
            require = 0
    )
    private Component skyblockua$translateShownLine(Component original) {
        return Bridge.translateTabLine(original);
    }
}
