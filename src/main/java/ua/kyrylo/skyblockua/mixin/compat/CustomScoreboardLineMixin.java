package ua.kyrylo.skyblockua.mixin.compat;

import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import ua.kyrylo.skyblockua.Bridge;

/*
 * Мод Custom Scoreboard ховає скорборд Hypixel і малює свій. Кожен його текстовий рядок
 * (і власні рядки на кшталт "Purse: 1,234", і рядки Hypixel, які він показує як є)
 * перетворюється на віджет у цьому методі, тож перекладаємо текст саме тут.
 * Свої дані мод уже розібрав з англійського оригіналу, тому переклад йому не заважає.
 */
@Pseudo
@Mixin(targets = "me.owdding.customscoreboard.core.ScoreboardLineKt")
public class CustomScoreboardLineMixin {

    @ModifyVariable(
            method = "asTextWidget(Lnet/minecraft/network/chat/Component;)Learth/terrarium/olympus/client/components/string/TextWidget;",
            at = @At("HEAD"),
            argsOnly = true,
            require = 0
    )
    private static Component skyblockua$translateLine(Component line) {
        return Bridge.translateSidebarLine(line);
    }
}
