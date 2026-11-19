package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.model.Project;
import com.vjstb.ledscheme.model.Scene;
import com.vjstb.ledscheme.settings.SettingsManager;
import java.io.File;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Папка вывода по умолчанию для экспортов (маски, пресеты, пакет документации) —
 * {@code <корень>/{проект}/{сцена}}, создаётся автоматически при первом обращении,
 * так что пользователю не нужно каждый раз вручную выбирать папку перед экспортом.
 * Явный выбор через «Выбрать папку…» по-прежнему имеет приоритет над этим значением.
 *
 * <p>Корень — {@link SettingsManager#activeProfile()}{@code
 * .getExportRootFolder()} (запрос пользователя: "добавить путь по умолчанию для
 * экспорта схем... в предпочтениях" — раньше был жёстко зашит как {@code
 * ~/Documents/Video}, теперь настраивается один раз в «Предпочтения → Генерация
 * масок», см. {@code ui.PreferencesDialog}), пусто/не задан — прежний
 * встроенный дефолт {@code ~/Documents/Video}. */
public final class OutputPaths {

    private static final String BUILTIN_DEFAULT_SUBPATH = "Documents" + File.separator + "Video";

    private OutputPaths() {
    }

    private static final Map<String, String> EXPORT_TERMS = Map.ofEntries(
            Map.entry("новый проект", "New Project"),
            Map.entry("новая сцена", "New Scene"),
            Map.entry("без названия", "Untitled"),
            Map.entry("без имени", "Unnamed"),
            Map.entry("3d-сцена", "3D Scene"),
            Map.entry("проекционная плоскость", "Projection Surface"),
            Map.entry("блок-схема", "Block Diagram"),
            Map.entry("схема питания", "Power Diagram"),
            Map.entry("схема сигнала", "Signal Diagram"),
            Map.entry("новый экран", "New Screen"),
            Map.entry("новый канвас", "New Canvas"),
            Map.entry("шаблон тз", "Brief Template"),
            Map.entry("группа экранов", "Screen Group"),
            Map.entry("группа плоскостей", "Surface Group"),
            Map.entry("экраны", "Screens"),
            Map.entry("сцены", "Scenes"),
            Map.entry("маски", "Masks"),
            Map.entry("канвасы", "Canvases"),
            Map.entry("питание", "Power"),
            Map.entry("сигнал", "Signal"),
            Map.entry("проект", "Project"),
            Map.entry("сцена", "Scene"),
            Map.entry("экран", "Screen"),
            Map.entry("поверхность", "Surface"),
            Map.entry("плоскость", "Surface"),
            Map.entry("кабинет", "Cabinet"),
            Map.entry("канвас", "Canvas"),
            Map.entry("холст", "Canvas"),
            Map.entry("маска", "Mask"),
            Map.entry("камера", "Camera"),
            Map.entry("ракурс", "View"),
            Map.entry("раскладка", "Layout"),
            Map.entry("маппинг", "Mapping"),
            Map.entry("контроллер", "Controller"),
            Map.entry("схема", "Diagram"),
            Map.entry("лист", "Sheet"),
            Map.entry("группа", "Group"),
            Map.entry("слой", "Layer"),
            Map.entry("пультовая", "Control Room"),
            Map.entry("копия", "Copy"));
    // Match complete terms, longest first. Digits, underscores and dashes separate filename parts.
    private static final Pattern EXPORT_TERM = Pattern.compile(
            EXPORT_TERMS.keySet().stream()
                    .sorted(java.util.Comparator.comparingInt(String::length).reversed())
                    .map(Pattern::quote)
                    .collect(Collectors.joining("|", "(?<![\\p{L}\\p{M}])(?:", ")(?![\\p{L}\\p{M}])")),
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    private static final String CYRILLIC = "абвгдеёжзийклмнопрстуфхцчшщъыьэюяіїєґў";
    private static final String[] LATIN = {
            "a", "b", "v", "g", "d", "e", "yo", "zh", "z", "i", "y", "k", "l", "m", "n", "o",
            "p", "r", "s", "t", "u", "f", "kh", "ts", "ch", "sh", "shch", "", "y", "", "e",
            "yu", "ya", "i", "yi", "ye", "g", "u"
    };

    public static String term(boolean english, String russianText, String englishText) {
        return english ? englishText : russianText;
    }

    /** One generated path component. Never apply to a full path selected by the user. */
    public static String name(String raw, boolean english) {
        if (!english) return sanitize(raw);
        if (raw == null || raw.isBlank()) return "Unnamed";
        StringBuilder ascii = new StringBuilder();
        String translated = EXPORT_TERM.matcher(raw).replaceAll(
                match -> EXPORT_TERMS.get(match.group().toLowerCase(Locale.ROOT)));
        translated.codePoints().forEach(cp -> {
            int index = CYRILLIC.indexOf(Character.toLowerCase(cp));
            if (index >= 0) {
                String letters = LATIN[index];
                if (!letters.isEmpty() && Character.isUpperCase(cp)) {
                    ascii.append(Character.toUpperCase(letters.charAt(0))).append(letters.substring(1));
                } else {
                    ascii.append(letters);
                }
            } else if (cp >= 32 && cp < 127) {
                ascii.append((char) cp);
            } else if (Character.isWhitespace(cp) || Character.isSpaceChar(cp)) {
                ascii.append(' ');
            } else {
                String folded = java.text.Normalizer.normalize(Character.toString(cp), java.text.Normalizer.Form.NFKD)
                        .replaceAll("\\p{M}+", "");
                if (folded.chars().allMatch(c -> c >= 32 && c < 127)) ascii.append(folded);
                else ascii.append("_u").append(Integer.toHexString(cp));
            }
        });
        String result = ascii.toString().strip().replaceAll("[. ]+$", "");
        if (result.isEmpty()) return "Unnamed";
        result = sanitize(result);
        return result.matches("(?i)(?:CON|NUL|AUX|PRN|COM[1-9]|LPT[1-9])(?:\\..*)?") ? "_" + result : result;
    }

    public static String sanitize(String name) {
        String s = name == null ? "" : name.trim();
        s = s.replaceAll("[\\\\/:*?\"<>|]+", "_").replaceAll("\\s+", " ");
        return s.isEmpty() ? "без имени" : s;
    }

    /** {@code <корень>/{проект}/{сцена}}; scene == null — без последнего уровня
     *  (для экспортов, не привязанных к одной сцене, например пакета документации
     *  всего проекта). Недостающие папки создаются немедленно. {@code settings}
     *  может быть {@code null} (нет активного профиля) — тогда используется
     *  встроенный дефолт, как и при пустом/незаданном {@code exportRootFolder}. */
    public static File defaultFolder(Project project, Scene scene, SettingsManager settings) {
        boolean english = settings != null && settings.getSettings().isEnglishExportNames();
        File dir = new File(resolveRoot(settings), name(project.getName(), english));
        if (scene != null) {
            dir = new File(dir, name(scene.getName(), english));
        }
        dir.mkdirs();
        return dir;
    }

    /** Файл спецификации СЦЕНЫ: {@code <папка>/<Сцена>/<Проект>_<Сцена>_спецификация.xlsx}
     *  — та же папка сцены, что пакет документации уже создаёт для схем и масок
     *  (запрос пользователя 2026-09-30, решение D6: спецификация считается на каждую
     *  сцену отдельно, общепроектного файла больше нет). Папки не создаёт — это делает
     *  вызывающая сторона перед записью, как и для остальных файлов пакета. */
    public static File sceneSpecFile(File root, Project project, Scene scene) {
        return sceneSpecFile(root, project, scene, false);
    }

    public static File sceneSpecFile(File root, Project project, Scene scene, boolean english) {
        File sceneFolder = new File(root, name(scene.getName(), english));
        return new File(sceneFolder, name(project.getName(), english) + "_" + name(scene.getName(), english)
                + term(english, "_спецификация.xlsx", "_Specification.xlsx"));
    }

    /** Package-private ради теста (см. {@code OutputPathsTest}) — не запускает
     *  {@code mkdirs()}, в отличие от {@link #defaultFolder}, поэтому тест
     *  builtin-дефолта не создаёт реальных папок в домашней директории машины,
     *  на которой гоняются тесты. */
    static File resolveRoot(SettingsManager settings) {
        String custom = settings != null ? settings.activeProfile().getExportRootFolder() : null;
        if (custom != null && !custom.isBlank()) {
            return new File(custom.trim());
        }
        return new File(System.getProperty("user.home"), BUILTIN_DEFAULT_SUBPATH);
    }
}
