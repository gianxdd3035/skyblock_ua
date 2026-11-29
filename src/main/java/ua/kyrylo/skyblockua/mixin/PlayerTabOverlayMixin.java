package ua.kyrylo.skyblockua.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.gui.components.PlayerTabOverlay;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import ua.kyrylo.skyblockua.Bridge;

/*
 * Таб-лист. Перекладаємо лише в момент малювання: getNameForDisplay() сам по собі не чіпаємо,
 * бо через нього інші моди (SkyHanni, Skyblocker) читають рядки таба й розбирають англійський текст.
 * Ширину колонок гра рахує за тим самим перекладеним рядком, тож нічого не налізає.
 */
@Mixin(PlayerTabOverlay.class)
public class PlayerTabOverlayMixin {

    @ModifyExpressionValue(
            method = "extractRenderState",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/components/PlayerTabOverlay;getNameForDisplay(Lnet/minecraft/client/multiplayer/PlayerInfo;)Lnet/minecraft/network/chat/Component;"),
            require = 0
    )
    private Component skyblockua$translateTabLine(Component original) {
        return Bridge.translateTabLine(original);
    }
}
