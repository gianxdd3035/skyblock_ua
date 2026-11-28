package ua.kyrylo.skyblockua.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import ua.kyrylo.skyblockua.Bridge;

/*
 * Переклад чату в момент показу. Гра розбиває кожне повідомлення на рядки під ширину чату
 * саме тут, тож підміняємо текст лише для цього розбиття.
 *
 * Саме повідомлення в історії чату не змінюється. Раніше переклад замінював його новим
 * об'єктом, і моди, що стискають повтори (Compacting: "... (12)"), не знаходили старе
 * повідомлення, щоб прибрати його, — у чаті з'являлися копії з лічильником.
 */
@Mixin(GuiMessage.class)
public class GuiMessageMixin {

    @ModifyExpressionValue(
            method = "splitLines",
            at = @At(value = "FIELD", target = "Lnet/minecraft/client/multiplayer/chat/GuiMessage;content:Lnet/minecraft/network/chat/Component;"),
            require = 0
    )
    private Component skyblockua$translateShownText(Component original) {
        return Bridge.translateChatForDisplay(original);
    }
}
