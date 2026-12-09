package ua.kyrylo.skyblockua;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;
import com.terraformersmc.modmenu.api.UpdateChannel;
import com.terraformersmc.modmenu.api.UpdateChecker;
import com.terraformersmc.modmenu.api.UpdateInfo;
import net.minecraft.network.chat.Component;

/*
 * Інтеграція з Mod Menu: кнопка налаштувань у списку модів і позначка «є оновлення».
 * Клас завантажується лише тоді, коли Mod Menu встановлено (точка входу "modmenu"
 * у fabric.mod.json), тож без Mod Menu мод працює як звичайно.
 */
public final class ModMenuCompat implements ModMenuApi {

    @Override
    public ConfigScreenFactory<?> getModConfigScreenFactory() {
        return ConfigScreen::new;
    }

    @Override
    public UpdateChecker getUpdateChecker() {
        if (!Config.get().checkUpdates) return null;
        /* Mod Menu викликає перевірку у своєму фоновому потоці, тож чекати відповіді тут можна. */
        return () -> {
            Updater.State s = Updater.checkNow();
            boolean available = s == Updater.State.AVAILABLE || s == Updater.State.DOWNLOADING || s == Updater.State.READY;
            return new UpdateInfo() {
                @Override
                public boolean isUpdateAvailable() {
                    return available;
                }

                @Override
                public Component getUpdateMessage() {
                    return Component.literal("Вийшла версія " + Updater.latest() + ". Онови в налаштуваннях мода.");
                }

                @Override
                public String getDownloadLink() {
                    return Updater.releaseUrl();
                }

                @Override
                public UpdateChannel getUpdateChannel() {
                    return UpdateChannel.RELEASE;
                }
            };
        };
    }
}
