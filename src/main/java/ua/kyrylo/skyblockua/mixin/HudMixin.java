package ua.kyrylo.skyblockua.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.gui.Hud;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import ua.kyrylo.skyblockua.Bridge;

/*
 * Те, що гра малює поверх світу: назва предмета над хотбаром і скорборд праворуч.
 * Підміняємо лише текст, який малюється; самі дані (предмет, рядки скорборду) не змінюються,
 * тож інші моди й далі читають англійський оригінал.
 */
@Mixin(Hud.class)
public class HudMixin {

    /*
     * Назва предмета, що з'являється над хотбаром, коли береш його в руку.
     * Ширину рядка гра рахує вже за перекладеним текстом, тож він стоїть по центру.
     */
    @ModifyExpressionValue(
            method = "extractSelectedItemName",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemStack;getHoverName()Lnet/minecraft/network/chat/Component;"),
            require = 0
    )
    private Component skyblockua$translateHeldItemName(Component original) {
        return Bridge.translateItemName(original);
    }

    /*
     * Рядок звичайного скорборду. Hypixel складає кожен рядок із префікса й суфікса команди,
     * тут вони вже з'єднані в один текст. Ширину скорборду гра рахує за цим самим рядком,
     * тому рамка підлаштовується під переклад.
     */
    @ModifyExpressionValue(
            method = "lambda$displayScoreboardSidebar$1",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/scores/PlayerTeam;formatNameForTeam(Lnet/minecraft/world/scores/Team;Lnet/minecraft/network/chat/Component;)Lnet/minecraft/network/chat/MutableComponent;"),
            require = 0
    )
    private MutableComponent skyblockua$translateSidebarLine(MutableComponent original) {
        Component t = Bridge.translateSidebarLine(original);
        return t == original ? original : t.copy();
    }
}
