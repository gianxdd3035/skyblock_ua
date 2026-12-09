package ua.kyrylo.skyblockua;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;

import java.nio.file.Path;
import java.util.function.Consumer;
import java.util.function.Function;

/*
 * Клієнтські команди (на сервер не надсилаються).
 *   /skyblockua     — меню налаштувань
 *   /ukr            — стан мода
 *   /ukr update     — перевірити й завантажити оновлення мода
 *   /ukr toggle     — увімкнути/вимкнути переклад
 *   /ukr names      — перекладати назви предметів чи ні
 *   /ukr lore | chat | scoreboard | tab | titles | hypixel — інші перемикачі
 *   /ukr reload     — перечитати словники
 *   /ukr dump       — зберегти неперекладені рядки у файл
 *   /ukr clear      — очистити список неперекладених
 */
public final class UaCommands {

    private UaCommands() {
    }

    public static void register(CommandDispatcher<FabricClientCommandSource> dispatcher) {
        dispatcher.register(ClientCommands.literal("skyblockua").executes(ctx -> {
            SkyblockUa.openMenu();
            return 1;
        }));
        dispatcher.register(ClientCommands.literal("ukr")
                .executes(UaCommands::status)
                .then(ClientCommands.literal("update").executes(UaCommands::update))
                .then(ClientCommands.literal("toggle").executes(ctx -> flip(ctx, "Переклад", c -> c.enabled, (c, v) -> c.enabled = v)))
                .then(ClientCommands.literal("names").executes(ctx -> flip(ctx, "Назви предметів", c -> c.translateNames, (c, v) -> c.translateNames = v)))
                .then(ClientCommands.literal("lore").executes(ctx -> flip(ctx, "Описи предметів", c -> c.translateLore, (c, v) -> c.translateLore = v)))
                .then(ClientCommands.literal("chat").executes(ctx -> flip(ctx, "Чат", c -> c.translateChat, (c, v) -> c.translateChat = v)))
                .then(ClientCommands.literal("scoreboard").executes(ctx -> flip(ctx, "Скорборд", c -> c.translateScoreboard, (c, v) -> c.translateScoreboard = v)))
                .then(ClientCommands.literal("tab").executes(ctx -> flip(ctx, "Таб-лист", c -> c.translateTab, (c, v) -> c.translateTab = v)))
                .then(ClientCommands.literal("titles").executes(ctx -> flip(ctx, "Заголовки меню", c -> c.translateTitles, (c, v) -> c.translateTitles = v)))
                .then(ClientCommands.literal("npc").executes(ctx -> flip(ctx, "Імена NPC і мобів", c -> c.translateNpcNames, (c, v) -> c.translateNpcNames = v)))
                .then(ClientCommands.literal("hypixel").executes(ctx -> flip(ctx, "Лише на Hypixel", c -> c.onlyOnHypixel, (c, v) -> c.onlyOnHypixel = v)))
                .then(ClientCommands.literal("collect").executes(ctx -> flip(ctx, "Збір неперекладеного", c -> c.collectMissing, (c, v) -> c.collectMissing = v)))
                .then(ClientCommands.literal("reload").executes(ctx -> {
                    SkyblockUa.reload();
                    say(ctx, "§aСловники перечитано: " + Bridge.TRANSLATOR.dict().size() + " записів.");
                    return 1;
                }))
                .then(ClientCommands.literal("dump").executes(ctx -> {
                    Path f = SkyblockUa.saveMissing();
                    say(ctx, "§aЗбережено " + Bridge.TRANSLATOR.missing().size() + " неперекладених рядків.");
                    /* клікабельні посилання: відкрити файл або папку з ним */
                    ctx.getSource().sendFeedback(Component.empty()
                            .append(link("[Відкрити файл]", f))
                            .append(Component.literal("  "))
                            .append(link("[Відкрити папку]", f.getParent())));
                    return 1;
                }))
                .then(ClientCommands.literal("clear").executes(ctx -> {
                    Bridge.TRANSLATOR.missing().clear();
                    say(ctx, "§aСписок неперекладених очищено.");
                    return 1;
                })));
    }

    /*
     * /ukr update: якщо нова версія вже знайдена, завантажити її; інакше перевірити.
     * Прогрес і результат видно в меню (/skyblockua).
     */
    private static int update(CommandContext<FabricClientCommandSource> ctx) {
        switch (Updater.state()) {
            case AVAILABLE -> {
                if (Updater.canSelfUpdate()) {
                    Updater.downloadAsync();
                    say(ctx, "§eЗавантажую версію " + Updater.latest() + "… Вона встановиться, коли закриєш гру.");
                } else {
                    say(ctx, "§eВийшла версія " + Updater.latest() + ", але тут мод не може оновитися сам. Завантаж її з GitHub:");
                    ctx.getSource().sendFeedback(Component.literal("[Сторінка релізу]").setStyle(Style.EMPTY
                            .withColor(net.minecraft.ChatFormatting.AQUA).withUnderlined(true)
                            .withClickEvent(new ClickEvent.OpenUrl(java.net.URI.create(Updater.releaseUrl())))));
                }
            }
            case DOWNLOADING -> say(ctx, "§eОновлення вже завантажується: " + Updater.progress() + "%.");
            case READY -> say(ctx, "§aВерсію " + Updater.latest() + " завантажено. Закрий гру, і вона встановиться.");
            case CHECKING -> say(ctx, "§7Перевірка вже триває, спробуй за кілька секунд.");
            default -> {
                Updater.checkAsync(true);
                say(ctx, "§7Перевіряю оновлення… Результат буде в /skyblockua, а нова версія з'явиться в чаті.");
                Updater.reportResultInChat();
            }
        }
        return 1;
    }

    private interface Setter {
        void set(Config c, boolean value);
    }

    private static int flip(CommandContext<FabricClientCommandSource> ctx, String what,
                            Function<Config, Boolean> getter, Setter setter) {
        Config c = Config.get();
        boolean value = !getter.apply(c);
        setter.set(c, value);
        Config.save();
        SkyblockUa.applyConfig();
        say(ctx, "§e" + what + ": " + (value ? "§aувімкнено" : "§cвимкнено"));
        return 1;
    }

    private static int status(CommandContext<FabricClientCommandSource> ctx) {
        Config c = Config.get();
        Consumer<String> line = s -> say(ctx, s);
        line.accept("§6SkyBlock UA");
        line.accept("§7Переклад: " + onOff(c.enabled) + "§7, на Hypixel зараз: " + onOff(Bridge.onHypixel(Minecraft.getInstance())));
        line.accept("§7Назви: " + onOff(c.translateNames) + "§7, описи: " + onOff(c.translateLore)
                + "§7, чат: " + onOff(c.translateChat) + "§7, скорборд: " + onOff(c.translateScoreboard) + "§7, таб: " + onOff(c.translateTab)
                + "§7, меню: " + onOff(c.translateTitles)
                + "§7, імена NPC і мобів: " + onOff(c.translateNpcNames));
        line.accept("§7Записів у словнику: §f" + Bridge.TRANSLATOR.dict().size()
                + "§7, неперекладених зібрано: §f" + Bridge.TRANSLATOR.missing().size());
        line.accept("§7Версія мода: §f" + Updater.currentPlain() + updateNote());
        line.accept("§7Меню налаштувань: §f/skyblockua");
        line.accept("§8/ukr toggle | names | lore | chat | scoreboard | tab | titles | npc | hypixel | collect | reload | dump | clear | update");
        return 1;
    }

    private static String updateNote() {
        return switch (Updater.state()) {
            case AVAILABLE -> "§e (вийшла " + Updater.latest() + ", /ukr update)";
            case DOWNLOADING -> "§e (завантажую " + Updater.latest() + ")";
            case READY -> "§a (" + Updater.latest() + " встановиться після виходу з гри)";
            case UP_TO_DATE -> "§a (остання)";
            default -> "";
        };
    }

    private static Component link(String text, Path target) {
        return Component.literal(text).setStyle(Style.EMPTY
                .withColor(net.minecraft.ChatFormatting.AQUA)
                .withUnderlined(true)
                .withClickEvent(new ClickEvent.OpenFile(target.toAbsolutePath())));
    }

    private static String onOff(boolean v) {
        return v ? "§aтак" : "§cні";
    }

    private static void say(CommandContext<FabricClientCommandSource> ctx, String text) {
        ctx.getSource().sendFeedback(Component.literal(text));
    }
}
