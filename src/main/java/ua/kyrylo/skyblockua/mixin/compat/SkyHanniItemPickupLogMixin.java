package ua.kyrylo.skyblockua.mixin.compat;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import ua.kyrylo.skyblockua.Bridge;

/*
 * Журнал підбирання предметів SkyHanni (Item Pickup Log, "+5 Enchanted Diamond").
 * Перекладаємо лише назву, яку він малює. Сам журнал зберігає англійську назву
 * (за нею він шукає предмет і рахує ціну), тож його логіка не змінюється.
 */
@Pseudo
@Mixin(targets = "at.hannibal2.skyhanni.features.inventory.ItemPickupLog$DisplayLayout")
public class SkyHanniItemPickupLogMixin {

    @ModifyArg(
            method = "_init_$lambda$2",
            at = @At(value = "INVOKE", target = "Lat/hannibal2/skyhanni/utils/renderables/primitives/TextRenderableKt;text$default(Lat/hannibal2/skyhanni/utils/renderables/Renderable$Companion;Ljava/lang/String;DLjava/awt/Color;Lat/hannibal2/skyhanni/utils/RenderUtils$HorizontalAlignment;Lat/hannibal2/skyhanni/utils/RenderUtils$VerticalAlignment;ILjava/lang/Object;)Lat/hannibal2/skyhanni/utils/renderables/primitives/StringRenderable;"),
            index = 1,
            require = 0
    )
    private static String skyblockua$translateItemName(String name) {
        return Bridge.translateLegacyName(name);
    }
}
