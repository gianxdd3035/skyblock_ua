package ua.kyrylo.skyblockua;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.layouts.GridLayout;
import net.minecraft.client.gui.layouts.HeaderAndFooterLayout;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;

import java.util.function.Consumer;

/*
 * Меню налаштувань мода. Відкривається командою /skyblockua або кнопкою налаштувань у Mod Menu.
 *
 * Кожен перемикач одразу зберігає config.json і застосовує зміну, як і команди /ukr.
 * Розкладка підлаштовується під ширину екрана: 3 колонки перемикачів, якщо вміщаються, інакше 2.
 */
public final class ConfigScreen extends Screen {

    private static final Component ON = Component.literal("так").withStyle(ChatFormatting.GREEN);
    private static final Component OFF = Component.literal("ні").withStyle(ChatFormatting.RED);
    private static final int GAP = 4;

    private final Screen parent;
    private HeaderAndFooterLayout layout;
    private StringWidget updateStatus;
    private Button updateButton;
    private int contentWidth;

    /* Тимчасовий напис на кнопці після дії («Перечитано» тощо). */
    private Button flashed;
    private Component flashedOriginal;
    private int flashTicks;

    private String shownStatus = "";
    private String shownButton = "";

    public ConfigScreen(Screen parent) {
        super(Component.literal("SkyBlock UA: налаштування"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        flashed = null;
        shownStatus = "";
        shownButton = "";
        layout = new HeaderAndFooterLayout(this);
        layout.addTitleHeader(title, font);

        int cols = width >= 480 ? 3 : 2;
        int bw = Math.min(150, (width - 20 - (cols - 1) * GAP) / cols);
        contentWidth = cols * bw + (cols - 1) * GAP;
        int sw = (contentWidth - 3 * GAP) / 4;

        LinearLayout body = LinearLayout.vertical().spacing(6);
        Config c = Config.get();

        /* Перемикачі перекладу */
        GridLayout grid = new GridLayout().spacing(GAP);
        GridLayout.RowHelper rows = grid.createRowHelper(cols);
        rows.addChild(toggle(bw, "Переклад", "Увесь переклад. Також клавіша U або /ukr toggle.",
                c.enabled, v -> c.enabled = v));
        rows.addChild(toggle(bw, "Лише Hypixel", "Перекладати тільки на серверах Hypixel.",
                c.onlyOnHypixel, v -> c.onlyOnHypixel = v));
        rows.addChild(toggle(bw, "Назви", "Назви предметів. Вимкни, щоб шукати на Аукціоні й Базарі англійською.",
                c.translateNames, v -> c.translateNames = v));
        rows.addChild(toggle(bw, "Описи", "Описи предметів (лор).",
                c.translateLore, v -> c.translateLore = v));
        rows.addChild(toggle(bw, "Чат", "Повідомлення сервера й діалоги NPC.",
                c.translateChat, v -> c.translateChat = v));
        rows.addChild(toggle(bw, "Скорборд", "Панель праворуч, зокрема з мода Custom Scoreboard.",
                c.translateScoreboard, v -> c.translateScoreboard = v));
        rows.addChild(toggle(bw, "Таб-лист", "Список за клавішею Tab: стати, бестіарій тощо. Ніки гравців не перекладаються.",
                c.translateTab, v -> c.translateTab = v));
        rows.addChild(toggle(bw, "Назви меню", "Заголовки меню (інвентарів).",
                c.translateTitles, v -> c.translateTitles = v));
        rows.addChild(toggle(bw, "Імена NPC", "Імена NPC і мобів над головою та в чаті.",
                c.translateNpcNames, v -> c.translateNpcNames = v));
        rows.addChild(toggle(bw, "Збір рядків", "Записувати неперекладені рядки у missing.tsv (для /ukr dump).",
                c.collectMissing, v -> c.collectMissing = v));
        body.addChild(grid);

        /* Інструменти */
        LinearLayout tools = LinearLayout.horizontal().spacing(GAP);
        tools.addChild(button(sw, "Перечитати", "Перечитати словники (/ukr reload).", b -> {
            SkyblockUa.reload();
            flash(b, "Записів: " + Bridge.TRANSLATOR.dict().size());
        }));
        tools.addChild(button(sw, "Папка мода", "Відкрити папку з config.json і missing.tsv.",
                b -> Util.getPlatform().openPath(Config.dir())));
        tools.addChild(button(sw, "Зберегти рядки", "Зберегти неперекладені рядки в missing.tsv (/ukr dump).", b -> {
            SkyblockUa.saveMissing();
            flash(b, "Збережено: " + Bridge.TRANSLATOR.missing().size());
        }));
        tools.addChild(button(sw, "Очистити рядки", "Очистити список неперекладених рядків (/ukr clear).", b -> {
            Bridge.TRANSLATOR.missing().clear();
            flash(b, "Очищено");
        }));
        body.addChild(tools);

        /* Оновлення */
        updateStatus = new StringWidget(Component.empty(), font);
        updateStatus.setMaxWidth(contentWidth);
        body.addChild(updateStatus, s -> s.alignHorizontallyCenter());
        LinearLayout update = LinearLayout.horizontal().spacing(GAP);
        updateButton = update.addChild(Button.builder(Component.empty(), b -> onUpdatePressed()).width(sw).build());
        update.addChild(button(sw, "Що нового", "Відкрити сторінку релізу на GitHub.",
                b -> ConfirmLinkScreen.confirmLinkNow(this, Updater.releaseUrl())));
        update.addChild(toggle(sw, "Перевіряти", "Під час запуску гри перевіряти, чи вийшла нова версія.",
                c.checkUpdates, v -> {
                    c.checkUpdates = v;
                    if (v) Updater.checkAsync(false);
                }));
        update.addChild(toggle(sw, "Автооновлення", "Нову версію завантажувати одразу. Встановиться, коли закриєш гру.",
                c.autoUpdate, v -> {
                    c.autoUpdate = v;
                    if (v && Updater.state() == Updater.State.AVAILABLE) Updater.downloadAsync();
                }));
        body.addChild(update);

        layout.addToContents(body);
        layout.addToFooter(Button.builder(Component.literal("Готово"), b -> onClose()).width(200).build());
        layout.visitWidgets(this::addRenderableWidget);
        refreshUpdate();
        layout.arrangeElements();
    }

    @Override
    public void tick() {
        if (flashed != null && --flashTicks <= 0) {
            flashed.setMessage(flashedOriginal);
            flashed = null;
        }
        refreshUpdate();
    }

    @Override
    public void onClose() {
        Config.save();
        minecraft.gui.setScreen(parent);
    }

    /* ---------------- оновлення ---------------- */

    private void onUpdatePressed() {
        switch (Updater.state()) {
            case AVAILABLE -> {
                if (Updater.canSelfUpdate()) Updater.downloadAsync();
                else ConfirmLinkScreen.confirmLinkNow(this, Updater.releaseUrl());
            }
            case READY -> minecraft.gui.setScreen(new ConfirmScreen(yes -> {
                if (yes) minecraft.stop();
                else minecraft.gui.setScreen(this);
            }, Component.literal("Закрити гру?"),
                    Component.literal("Версія " + Updater.latest() + " встановиться, щойно гра закриється. Потім просто запусти її знову.")));
            case CHECKING, DOWNLOADING -> {
            }
            default -> Updater.checkAsync(true);
        }
    }

    private void refreshUpdate() {
        String cur = Updater.currentPlain();
        String latest = Updater.latest();
        String status;
        String label;
        String tip;
        boolean active = true;
        switch (Updater.state()) {
            case CHECKING -> {
                status = "§7Версія " + cur + " · перевіряю оновлення…";
                label = "Перевіряю…";
                tip = "";
                active = false;
            }
            case UP_TO_DATE -> {
                status = "§7Версія " + cur + " · §aце остання версія";
                label = "Перевірити";
                tip = "Перевірити ще раз.";
            }
            case AVAILABLE -> {
                status = "§7Версія " + cur + " · §eвийшла " + latest;
                if (Updater.canSelfUpdate()) {
                    label = "§aОновити";
                    tip = "Завантажити версію " + latest + ". Вона встановиться, коли закриєш гру.";
                } else {
                    label = "Завантажити";
                    tip = "Сам мод тут оновитися не може (гра запущена не з jar). Відкрити сторінку релізу.";
                }
            }
            case DOWNLOADING -> {
                status = "§7Завантажую " + latest + "… " + Updater.progress() + "%";
                label = Updater.progress() + "%";
                tip = "";
                active = false;
            }
            case READY -> {
                status = "§aВерсію " + latest + " завантажено. Встановиться після виходу з гри.";
                label = "Закрити гру";
                tip = "Закрити гру зараз, щоб встановити оновлення.";
            }
            case FAILED -> {
                status = "§cНе вдалося: " + Updater.error();
                label = "Ще раз";
                tip = "Перевірити оновлення ще раз.";
            }
            default -> {
                status = "§7Версія " + cur;
                label = "Перевірити";
                tip = "Перевірити, чи вийшла нова версія.";
            }
        }
        if (!status.equals(shownStatus)) {
            shownStatus = status;
            /* ширина рядка рахується від тексту (не більше contentWidth), тож перецентровуємо */
            updateStatus.setMessage(Component.literal(status));
            layout.arrangeElements();
        }
        if (!label.equals(shownButton)) {
            shownButton = label;
            updateButton.setMessage(Component.literal(label));
            updateButton.setTooltip(tip.isEmpty() ? null : Tooltip.create(Component.literal(tip)));
        }
        updateButton.active = active;
    }

    /* ---------------- віджети ---------------- */

    private CycleButton<Boolean> toggle(int w, String label, String tip, boolean value, Consumer<Boolean> set) {
        return CycleButton.booleanBuilder(ON, OFF, value)
                .withTooltip(v -> Tooltip.create(Component.literal(tip)))
                .create(0, 0, w, 20, Component.literal(label), (button, v) -> {
                    set.accept(v);
                    Config.save();
                    SkyblockUa.applyConfig();
                });
    }

    private static Button button(int w, String label, String tip, Button.OnPress onPress) {
        return Button.builder(Component.literal(label), onPress)
                .width(w)
                .tooltip(Tooltip.create(Component.literal(tip)))
                .build();
    }

    private void flash(Button b, String text) {
        if (flashed != null && flashed != b) flashed.setMessage(flashedOriginal);
        if (flashed != b) flashedOriginal = b.getMessage();
        flashed = b;
        flashTicks = 40;
        b.setMessage(Component.literal(text).withStyle(ChatFormatting.GREEN));
    }
}
