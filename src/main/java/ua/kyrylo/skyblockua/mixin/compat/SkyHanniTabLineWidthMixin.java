package ua.kyrylo.skyblockua.mixin.compat;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import ua.kyrylo.skyblockua.Bridge;

/*
 * Ширина рядка в компактному табі SkyHanni: з неї рахується ширина колонок і центрування
 * заголовків. Рахуємо за тим самим перекладеним текстом, що й малюється (SkyHanniCompactTabMixin).
 */
@Pseudo
@Mixin(targets = "at.hannibal2.skyhanni.features.misc.compacttablist.TabLine")
public class SkyHanniTabLineWidthMixin {

    @ModifyExpressionValue(
            method = "getWidth",
            at = @At(value = "FIELD", target = "Lat/hannibal2/skyhanni/features/misc/compacttablist/TabLine;component:Lnet/minecraft/network/chat/Component;"),
            require = 0
    )
    private Component skyblockua$translatedForWidth(Component original) {
        return Bridge.translateTabLine(original);
    }
}
