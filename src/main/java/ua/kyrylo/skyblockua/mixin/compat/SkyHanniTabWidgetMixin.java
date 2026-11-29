package ua.kyrylo.skyblockua.mixin.compat;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import ua.kyrylo.skyblockua.Bridge;

import java.util.List;

/*
 * SkyHanni: функція Tab Widget Display показує на екрані віджети з таб-листа
 * (наприклад "Pet: [Lvl 100] Flying Fish / MAX LEVEL"). Рядки вона бере з даних таб-листа
 * щокадру, тут — перед малюванням — підміняємо їх перекладом.
 * Самі дані таб-листа не змінюються, тож решта SkyHanni читає англійський оригінал.
 */
@Pseudo
@Mixin(targets = "at.hannibal2.skyhanni.features.gui.TabWidgetDisplay$Companion")
public class SkyHanniTabWidgetMixin {

    @ModifyExpressionValue(
            method = "onGuiRenderOverlay",
            at = @At(value = "INVOKE", target = "Lat/hannibal2/skyhanni/data/model/TabWidget;getLines()Ljava/util/List;"),
            require = 0
    )
    private List<Component> skyblockua$translateLines(List<Component> lines) {
        return Bridge.translateHudLines(lines);
    }
}
