package ua.kyrylo.skyblockua.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import ua.kyrylo.skyblockua.Bridge;

/*
 * Переклад чату в момент показу. Саме повідомлення в історії чату не змінюється.
 * Раніше переклад замінював його новим об'єктом, і моди, що стискають повтори
 * (Compacting: "... (12)"), не знаходили старе повідомлення, щоб прибрати його, —
 * у чаті з'являлися копії з лічильником.
 */
@Mixin(GuiMessage.class)
public class GuiMessageMixin {

    /* Звичайний шлях: гра розбиває повідомлення на рядки під ширину чату саме тут. */
    @ModifyExpressionValue(
            method = "splitLines",
            at = @At(value = "FIELD", target = "Lnet/minecraft/client/multiplayer/chat/GuiMessage;content:Lnet/minecraft/network/chat/Component;"),
            require = 0
    )
    private Component skyblockua$translateShownText(Component original) {
        return Bridge.translateChatForDisplay(original);
    }

    /*
     * Моди, які на Hypixel розбивають повідомлення на рядки самі (Better Hypixel Chat),
     * беруть текст через content(). Переклад віддаємо лише поки це повідомлення
     * показується (див. ChatComponentMixin); решту часу всі бачать англійський оригінал.
     */
    @ModifyReturnValue(method = "content", at = @At("RETURN"), require = 0)
    private Component skyblockua$contentWhileShown(Component original) {
        return Bridge.chatContentWhileShown((GuiMessage) (Object) this, original);
    }
}
