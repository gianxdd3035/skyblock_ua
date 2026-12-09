package ua.kyrylo.skyblockua;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.inventory.Slot;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import ua.kyrylo.skyblockua.mixin.ChatComponentAccessor;

import java.io.IOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/*
 * Точка входу мода.
 */
public final class SkyblockUa implements ClientModInitializer {

    public static final String MOD_ID = "skyblockua";
    public static final Logger LOGGER = LoggerFactory.getLogger("SkyBlock UA");

    private static KeyMapping toggleKey;
    /* Меню, яке треба відкрити на наступному тіку (команда з чату: спершу має закритися чат). */
    private static boolean openMenuNextTick;

    @Override
    public void onInitializeClient() {
        Config.load();
        reload();

        KeyMapping.Category category = KeyMapping.Category.register(Identifier.fromNamespaceAndPath(MOD_ID, "main"));
        toggleKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.skyblockua.toggle", InputConstants.Type.KEYSYM, InputConstants.KEY_U, category));

        ClientTickEvents.END_CLIENT_TICK.register(SkyblockUa::onTick);
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> UaCommands.register(dispatcher));
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
            saveMissing();
            Updater.onClientStopping();
        });
        Updater.init();

        /*
         * Сканування меню: поки відкрите будь-яке меню з предметами, раз на секунду
         * проганяємо через перекладач тултіпи ВСІХ предметів у ньому. Так неперекладені рядки
         * записуються, навіть якщо не наводити на кожен предмет.
         */
        ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
            if (screen instanceof AbstractContainerScreen<?> container) {
                ScreenEvents.afterTick(screen).register(s -> scanMenu(client, container));
            }
        });
    }

    /* Перечитати словники й застосувати налаштування. */
    public static void reload() {
        Bridge.TRANSLATOR.setDict(Dictionaries.loadAll());
        applyConfig();
    }

    public static void applyConfig() {
        Config c = Config.get();
        Bridge.TRANSLATOR.translateNames = c.translateNames;
        Bridge.TRANSLATOR.collectMissing = c.collectMissing;
        Bridge.TRANSLATOR.translateNpcs = c.translateNpcNames;
        Bridge.clearCache();
        refreshChat();
    }

    private static void onTick(Minecraft client) {
        while (toggleKey.consumeClick()) {
            Config c = Config.get();
            c.enabled = !c.enabled;
            Config.save();
            Bridge.clearCache();
            refreshChat();
            client.gui.hud.setOverlayMessage(Component.literal(
                    c.enabled ? "§aSkyBlock UA: переклад увімкнено" : "§cSkyBlock UA: переклад вимкнено"), false);
        }
        if (openMenuNextTick) {
            openMenuNextTick = false;
            client.gui.setScreen(new ConfigScreen(client.gui.screen()));
        }
        Updater.tick(client);
        autoSaveMissing();
    }

    /* Відкрити меню налаштувань (з команди /skyblockua). */
    public static void openMenu() {
        openMenuNextTick = true;
    }

    private static int scanCooldown;

    private static void scanMenu(Minecraft client, AbstractContainerScreen<?> screen) {
        if (!Config.get().collectMissing || !Bridge.active() || client.player == null) return;
        if (scanCooldown-- > 0) return;
        scanCooldown = 20;
        /*
         * Читаємо назву й опис прямо з даних предмета, а не через getTooltipLines:
         * так не викликаються обробники тултіпів інших модів (SkyHanni, Skyblocker)
         * і ми бачимо саме текст Hypixel без доданих модами рядків.
         */
        for (Slot slot : screen.getMenu().slots) {
            ItemStack stack = slot.getItem();
            if (stack.isEmpty()) continue;
            List<Component> lines = new ArrayList<>();
            lines.add(stack.getHoverName());
            ItemLore lore = stack.get(DataComponents.LORE);
            if (lore != null) lines.addAll(lore.lines());
            Bridge.recordTooltip(lines);
        }
    }

    /*
     * Файл неперекладених рядків сам зберігається кожні 2 хвилини, якщо з'явилося щось нове,
     * тож /ukr dump потрібен лише щоб отримати посилання на файл.
     */
    private static int autoSaveTicks;
    private static int lastSavedSize = -1;

    private static void autoSaveMissing() {
        if (++autoSaveTicks < 20 * 120) return;
        autoSaveTicks = 0;
        int size = Bridge.TRANSLATOR.missing().size();
        if (size != lastSavedSize) {
            lastSavedSize = size;
            saveMissing();
        }
    }

    /*
     * Чат перекладається в момент показу (див. GuiMessageMixin): у самій історії чату
     * повідомлення лишаються англійськими. Після перемикання перекладу чи перечитування
     * словників перебудовуємо видимі рядки, щоб зміни було видно одразу, і в обидва боки.
     */
    public static void refreshChat() {
        Minecraft client = Minecraft.getInstance();
        if (client == null || client.gui == null || client.gui.hud == null) return;
        ChatComponent chat = client.gui.hud.getChat();
        if (chat != null) ((ChatComponentAccessor) chat).skyblockua$refreshTrimmedMessages();
    }

    public static Path missingFile() {
        return Config.dir().resolve("missing.tsv");
    }

    /* Зберегти неперекладені рядки у файл. */
    public static Path saveMissing() {
        Path f = missingFile();
        try {
            Files.createDirectories(f.getParent());
            try (Writer w = Files.newBufferedWriter(f, StandardCharsets.UTF_8)) {
                Bridge.TRANSLATOR.missing().write(w);
            }
        } catch (IOException e) {
            LOGGER.warn("Could not save missing lines", e);
        }
        return f;
    }
}
