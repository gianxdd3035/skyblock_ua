package ua.kyrylo.skyblockua;

import com.google.common.collect.MapMaker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import ua.kyrylo.skyblockua.core.Lines;
import ua.kyrylo.skyblockua.core.Seg;
import ua.kyrylo.skyblockua.core.Translator;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/*
 * Міст між Minecraft і рушієм перекладу:
 * Component -> список шматків -> переклад -> новий Component.
 */
public final class Bridge {

    public static final McStyleOps OPS = new McStyleOps();
    public static final Translator<Style> TRANSLATOR = new Translator<>(OPS);

    /*
     * Тултіп перемальовується щокадру, тому результати кешуються за текстом із кольорами.
     * Чат має окремий кеш (CHAT_CACHE), бо в ньому важливі дії при кліку.
     */
    private static final int CACHE_SIZE = 8192;
    private static final Map<String, Optional<Component>> CACHE = new LinkedHashMap<>(1024, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Optional<Component>> eldest) {
            return size() > CACHE_SIZE;
        }
    };

    private Bridge() {
    }

    /* Кеш для рядків, які малюються як FormattedCharSequence (тултіпи, Iconographic). */
    private static final Map<String, Optional<FormattedCharSequence>> SEQ_CACHE = new LinkedHashMap<>(1024, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Optional<FormattedCharSequence>> eldest) {
            return size() > CACHE_SIZE;
        }
    };

    public static void clearCache() {
        CACHE.clear();
        SEQ_CACHE.clear();
        TAG_CACHE.clear();
        CHAT_CACHE.clear();
        LEGACY_NAME_CACHE.clear();
    }

    /*
     * Переклади повідомлень чату за самим об'єктом повідомлення (а не за текстом):
     * два однакові на вигляд повідомлення можуть мати різні дії при кліку.
     * Ключі слабкі — запис зникає разом із повідомленням.
     */
    private static final Map<Component, Component> CHAT_CACHE = new MapMaker().weakKeys().makeMap();
    private static final Component NO_TRANSLATION = Component.empty();

    /*
     * Повідомлення чату на екрані. Викликається, коли чат розбиває повідомлення на рядки
     * для показу. Саме повідомлення в історії чату лишається англійським, тож моди,
     * які шукають або прибирають повідомлення (стискання повторів, фільтри), бачать оригінал.
     */
    public static Component translateChatForDisplay(Component content) {
        if (content == null || !Config.get().translateChat || !active()) return content;
        Component cached = CHAT_CACHE.get(content);
        if (cached == null) {
            Component t = translate(content, Translator.Kind.CHAT);
            cached = t == null ? NO_TRANSLATION : t;
            CHAT_CACHE.put(content, cached);
        }
        return cached == NO_TRANSLATION ? content : cached;
    }

    /* Повідомлення, яке саме зараз розбивається на рядки для показу (лише потік гри). */
    private static GuiMessage showing;

    public static void beginChatDisplay(GuiMessage message) {
        showing = message;
    }

    public static void endChatDisplay() {
        showing = null;
    }

    /* Текст повідомлення для content(): переклад лише для того, що зараз показується. */
    public static Component chatContentWhileShown(GuiMessage message, Component content) {
        if (showing != message || message == null) return content;
        return translateChatForDisplay(content);
    }

    /*
     * Рядки HUD інших модів, узяті з таб-листа (SkyHanni Tab Widget Display).
     * Перекладаються так само, як скорборд, і вмикаються тим самим перемикачем.
     */
    public static List<Component> translateHudLines(List<Component> lines) {
        if (lines == null || lines.isEmpty() || !Config.get().translateScoreboard || !active()) return lines;
        List<Component> out = null;
        for (int i = 0; i < lines.size(); i++) {
            Component line = lines.get(i);
            Component t = line == null ? null : translate(line, Translator.Kind.SIDEBAR);
            if (t != null) {
                if (out == null) out = new ArrayList<>(lines);
                out.set(i, t);
            }
        }
        return out == null ? lines : out;
    }

    /*
     * Рядки гравців у табі ("[312] gianxdd ♲", "[MVP+] Name", "[M] Name" у підземеллі) не чіпаємо,
     * щоб нік, схожий на слово зі словника (гравець "Forest"), не перетворився на «Ліс».
     */
    private static final java.util.regex.Pattern TAB_PLAYER = java.util.regex.Pattern.compile(
            "^\\s*\\[(?:\\d{1,4}|[A-Z]|VIP\\+?|MVP\\+{0,2}|YOUTUBE|ADMIN|GM|MOD|HELPER|OWNER|PIG\\+*|INNIT|EVENTS|MCP)] ");

    /* Рядок таб-листа (ванільного або компактного таба SkyHanni). Без перекладу повертає оригінал. */
    public static Component translateTabLine(Component line) {
        if (line == null || !Config.get().translateTab || !active()) return line;
        if (TAB_PLAYER.matcher(line.getString()).find()) return line;
        Component t = translate(line, Translator.Kind.TAB);
        return t == null ? line : t;
    }

    /* Назва предмета, яку інший мод зберігає рядком із кодами кольору (журнал підбирання SkyHanni). */
    private static final Map<String, String> LEGACY_NAME_CACHE = new LinkedHashMap<>(256, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
            return size() > 2048;
        }
    };

    public static String translateLegacyName(String legacy) {
        if (legacy == null || legacy.isEmpty() || !Config.get().translateNames || !active()) return legacy;
        String cached = LEGACY_NAME_CACHE.get(legacy);
        if (cached != null) return cached;
        List<Seg<Style>> segs = new ArrayList<>();
        Lines.appendLegacy(segs, legacy, Style.EMPTY, OPS);
        List<Seg<Style>> r = segs.isEmpty() ? null : TRANSLATOR.translate(segs, Translator.Kind.NAME);
        String out = r == null ? legacy : Lines.legacy(r, OPS);
        LEGACY_NAME_CACHE.put(legacy, out);
        return out;
    }

    /* Рядок скорборду праворуч. Без перекладу повертає оригінал. */
    public static Component translateSidebarLine(Component line) {
        if (line == null || !Config.get().translateScoreboard || !active()) return line;
        Component t = translate(line, Translator.Kind.SIDEBAR);
        return t == null ? line : t;
    }

    /* Чи треба зараз перекладати взагалі. */
    public static boolean active() {
        Config c = Config.get();
        if (!c.enabled) return false;
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || !mc.isSameThread()) return false;
        return !c.onlyOnHypixel || onHypixel(mc);
    }

    public static boolean onHypixel(Minecraft mc) {
        ServerData server = mc.getCurrentServer();
        if (server == null || server.ip == null) return false;
        String host = server.ip.trim().toLowerCase(Locale.ROOT).replaceFirst(":\\d+$", "");
        if (host.endsWith(".")) host = host.substring(0, host.length() - 1);
        return host.equals("hypixel.net") || host.endsWith(".hypixel.net")
                || host.equals("hypixel.io") || host.endsWith(".hypixel.io");
    }

    /* Розкласти Component на шматки з повністю обчисленим стилем. */
    public static List<Seg<Style>> flatten(Component component) {
        List<Seg<Style>> out = new ArrayList<>();
        component.visit((style, text) -> {
            Lines.appendLegacy(out, text, style, OPS);
            return Optional.empty();
        }, Style.EMPTY);
        return out;
    }

    /* Скласти Component назад. */
    public static Component build(List<Seg<Style>> segs) {
        MutableComponent root = Component.empty();
        for (Seg<Style> s : segs) {
            if (!s.text().isEmpty()) root.append(Component.literal(s.text()).setStyle(s.style()));
        }
        return root;
    }

    /* Розкласти FormattedCharSequence (текст, уже готовий до малювання) на шматки. */
    public static List<Seg<Style>> flatten(FormattedCharSequence sequence) {
        List<Seg<Style>> out = new ArrayList<>();
        StringBuilder buf = new StringBuilder();
        Style[] current = {null};
        sequence.accept((index, style, codePoint) -> {
            if (current[0] != null && !current[0].equals(style) && buf.length() > 0) {
                Lines.appendLegacy(out, buf.toString(), current[0], OPS);
                buf.setLength(0);
            }
            current[0] = style;
            buf.appendCodePoint(codePoint);
            return true;
        });
        if (buf.length() > 0) Lines.appendLegacy(out, buf.toString(), current[0], OPS);
        return out;
    }

    /*
     * Перекласти рядок, який малюється як FormattedCharSequence.
     * Повертає перекладений рядок або той самий, якщо перекладати нічого.
     */
    public static FormattedCharSequence translateSequence(FormattedCharSequence sequence, Translator.Kind kind) {
        if (sequence == null || !Config.get().translateLore || !active()) return sequence;
        List<Seg<Style>> segs = flatten(sequence);
        if (segs.isEmpty()) return sequence;
        if (kind == Translator.Kind.ANY && customLoadoutName(Lines.plain(segs))) return sequence;
        if (kind == Translator.Kind.ANY) {
            List<Seg<Style>> rabbit = rabbitMenuName(segs);
            if (rabbit != null) return build(rabbit).getVisualOrderText();
        }
        String key = kind.ordinal() + "|" + Lines.legacy(segs, OPS);
        Optional<FormattedCharSequence> cached = SEQ_CACHE.get(key);
        if (cached == null) {
            List<Seg<Style>> r = TRANSLATOR.translate(segs, kind);
            cached = Optional.ofNullable(r == null ? null : build(r).getVisualOrderText());
            SEQ_CACHE.put(key, cached);
        }
        return cached.orElse(sequence);
    }

    /*
     * Комплекти (меню Loadouts) гравець може називати як завгодно: "Mining", "Slayer" тощо.
     * Таку назву не перекладаємо, інакше вона перетвориться на «Гірництво» чи збіжиться з чимось
     * зі словника. Перекладається лише стандартна назва "Loadout 3" (→ «Комплект №3»)
     * і кнопки меню. Перевіряємо лише в самому меню: рядок має збігатися з назвою предмета в ньому.
     */
    private static final Pattern LOADOUTS_TITLE = Pattern.compile("(?:\\(\\d+/\\d+\\) )?Loadouts?");
    private static final Pattern DEFAULT_LOADOUT = Pattern.compile("Loadout \\d+");
    private static final Set<String> LOADOUT_BUTTONS = Set.of("Go Back", "Close", "Next Page", "Previous Page", "Loadouts");

    static boolean customLoadoutName(String plain) {
        String name = plain.strip();
        if (name.isEmpty() || DEFAULT_LOADOUT.matcher(name).matches() || LOADOUT_BUTTONS.contains(name)) return false;
        return isItemNameInMenu(name, title -> LOADOUTS_TITLE.matcher(title).matches());
    }

    /*
     * Кролики Хоппіті мають імена-слова ("Carrot", "Egg", "Copper", "Magic"), тому їх перекладаємо
     * лише як назви предметів у меню Хоппіті (колекція, крамниця) і кролика-кілера: там "Carrot" — «Морквинка», а не «Морква».
     */
    static List<Seg<Style>> rabbitMenuName(List<Seg<Style>> segs) {
        String name = Lines.plain(segs).strip();
        if (name.isEmpty()) return null;
        if (!isItemNameInMenu(name, title -> title.contains("Hoppity") || title.contains("Hitman"))) return null;
        return TRANSLATOR.translateRabbitName(segs);
    }

    /* Чи відкрите меню з потрібним заголовком і чи рядок — назва якогось предмета в ньому (без інвентаря гравця). */
    private static boolean isItemNameInMenu(String name, java.util.function.Predicate<String> titleMatches) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.gui == null || !(mc.gui.screen() instanceof AbstractContainerScreen<?> screen)) return false;
        if (!titleMatches.test(screen.getTitle().getString())) return false;
        for (Slot slot : screen.getMenu().slots) {
            if (slot.container instanceof Inventory) continue;
            ItemStack stack = slot.getItem();
            if (!stack.isEmpty() && stack.getHoverName().getString().strip().equals(name)) return true;
        }
        return false;
    }

    /* Як translate(), але повертає оригінал, якщо перекладу немає або переклад зараз вимкнено. */
    public static Component translateOrSame(Component component, Translator.Kind kind) {
        if (component == null || !Config.get().translateLore || !active()) return component;
        Component t = translate(component, kind);
        return t == null ? component : t;
    }

    /* Назва предмета над хотбаром (коли береш предмет у руку). Без перекладу повертає оригінал. */
    public static Component translateItemName(Component name) {
        if (name == null || !Config.get().translateNames || !active()) return name;
        Component t = translate(name, Translator.Kind.NAME);
        return t == null ? name : t;
    }

    /* Перекласти один рядок. Повертає null, якщо перекладу немає. */
    public static Component translate(Component component, Translator.Kind kind) {
        List<Seg<Style>> segs = flatten(component);
        if (segs.isEmpty()) return null;
        if ((kind == Translator.Kind.NAME || kind == Translator.Kind.ANY) && customLoadoutName(Lines.plain(segs))) {
            return null;
        }
        if (kind == Translator.Kind.NAME || kind == Translator.Kind.ANY) {
            List<Seg<Style>> rabbit = rabbitMenuName(segs);
            if (rabbit != null) return build(rabbit);
        }
        if (kind == Translator.Kind.CHAT) {
            List<Seg<Style>> r = translateLines(segs, kind);
            return r == null ? null : build(r);
        }
        String key = kind.ordinal() + "|" + Lines.legacy(segs, OPS);
        Optional<Component> cached = CACHE.get(key);
        if (cached != null) return cached.orElse(null);
        List<Seg<Style>> r = translateLines(segs, kind);
        Component result = r == null ? null : build(r);
        CACHE.put(key, Optional.ofNullable(result));
        return result;
    }

    /*
     * Повідомлення з кількох рядків ("Ти мусиш двічі натиснути...\nЦе можна вимкнути...",
     * "-----\n[MVP+] gianxdd entered Glacite Mineshafts!\n-----") перекладаємо по рядку:
     * цілим воно не знайдеться в словнику, і раніше лишався лише переклад окремих слів.
     */
    private static List<Seg<Style>> translateLines(List<Seg<Style>> segs, Translator.Kind kind) {
        if (Lines.plain(segs).indexOf('\n') < 0) return TRANSLATOR.translate(segs, kind);
        List<List<Seg<Style>>> lines = new ArrayList<>();
        List<Style> breaks = new ArrayList<>();
        List<Seg<Style>> current = new ArrayList<>();
        for (Seg<Style> seg : segs) {
            String t = seg.text();
            int from = 0;
            for (int i = 0; i < t.length(); i++) {
                if (t.charAt(i) != '\n') continue;
                if (i > from) current.add(new Seg<>(t.substring(from, i), seg.style()));
                lines.add(current);
                breaks.add(seg.style());
                current = new ArrayList<>();
                from = i + 1;
            }
            if (from < t.length()) current.add(new Seg<>(t.substring(from), seg.style()));
        }
        lines.add(current);
        boolean any = false;
        List<Seg<Style>> out = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            List<Seg<Style>> line = lines.get(i);
            List<Seg<Style>> r = line.isEmpty() ? null : TRANSLATOR.translate(line, kind);
            if (r != null) any = true;
            out.addAll(r != null ? r : line);
            if (i < breaks.size()) out.add(new Seg<>("\n", breaks.get(i)));
        }
        return any ? out : null;
    }

    /*
     * Лише записати неперекладені рядки тултіпа (для сканування меню).
     * Результати кешуються, тож повторне сканування того самого меню майже нічого не коштує.
     */
    /*
     * Назва зачарування для Iconographic: він сам будує тег навколо назви (фон під текст рахує
     * за шириною назви), тому підміняємо назву ще до того, як тег побудовано.
     */
    public static String translateEnchantName(String name) {
        if (name == null || !translatesEnchantNames()) return name;
        String ua = TRANSLATOR.lookupPlain(name);
        if (ua != null) return ua;
        if (Config.get().collectMissing) TRANSLATOR.missing().record(Translator.Kind.ANY, name.strip(), name);
        return name;
    }

    /* Підпис над головою сутності (не гравця): імена NPC і "CLICK" на голограмах */
    public static Component translateNameTag(Component tag) {
        if (tag == null || !active()) return tag;
        Component cached = TAG_CACHE.get(tag);
        if (cached != null) return cached;
        List<Seg<Style>> segs = flatten(tag);
        List<Seg<Style>> r = TRANSLATOR.translateTag(segs);
        Component out = r == null ? tag : build(r);
        TAG_CACHE.put(tag, out);
        return out;
    }

    private static final Map<Component, Component> TAG_CACHE = java.util.Collections.synchronizedMap(
            new java.util.LinkedHashMap<>(256, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<Component, Component> eldest) {
                    return size() > 2048;
                }
            });

    public static boolean translatesEnchantNames() {
        return Config.get().translateLore && active();
    }

    public static void recordTooltip(List<Component> lines) {
        if (lines == null) return;
        for (int i = 0; i < lines.size(); i++) {
            translate(lines.get(i), i == 0 ? Translator.Kind.NAME : Translator.Kind.LORE);
        }
    }

    /*
     * Перекласти тултіп предмета: перший рядок — назва, решта — опис.
     * Повертає новий список або той самий, якщо нічого не змінилося.
     */
    public static List<Component> translateTooltip(List<Component> lines) {
        Config c = Config.get();
        if (lines == null || lines.isEmpty() || !active()) return lines;
        /* З Iconographic рядки лишаються англійськими до малювання (див. IconographicCompat) */
        if (IconographicCompat.PRESENT) return lines;
        List<Component> out = null;
        for (int i = 0; i < lines.size(); i++) {
            Translator.Kind kind = i == 0 ? Translator.Kind.NAME : Translator.Kind.LORE;
            if (kind == Translator.Kind.LORE && !c.translateLore) break;
            Component t = translate(lines.get(i), kind);
            if (t == null) continue;
            if (out == null) out = new ArrayList<>(lines);
            out.set(i, t);
        }
        return out == null ? lines : out;
    }
}
