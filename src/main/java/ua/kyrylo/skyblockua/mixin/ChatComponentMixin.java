package ua.kyrylo.skyblockua.mixin;

import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ua.kyrylo.skyblockua.Bridge;

/*
 * Межі моменту, коли повідомлення перетворюється на рядки чату на екрані.
 * Лише всередині цих меж GuiMessage.content() повертає переклад (див. GuiMessageMixin).
 * Фільтри вкладок і пошуку (Enhanced Chat) спрацьовують ще до цього, тож бачать оригінал.
 */
@Mixin(ChatComponent.class)
public class ChatComponentMixin {

    @Inject(method = "addMessageToDisplayQueue", at = @At("HEAD"), require = 0)
    private void skyblockua$beginShowing(GuiMessage message, CallbackInfo ci) {
        Bridge.beginChatDisplay(message);
    }

    @Inject(method = "addMessageToDisplayQueue", at = @At("RETURN"), require = 0)
    private void skyblockua$endShowing(GuiMessage message, CallbackInfo ci) {
        Bridge.endChatDisplay();
    }
}
