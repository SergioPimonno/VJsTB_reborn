package com.vjstb.ledscheme.service.tz;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.model.TzTemplate;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.vjstb.ledscheme.AppPaths;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Локальная библиотека шаблонов ТЗ: {@code <каталог данных>/tz-templates.json}. Серверная библиотека для команды
 * (решение пользователя 2026-11-13) — следующий шаг; формат шаблона в JSON уже тот же. Файла нет или он повреждён —
 * возвращается встроенный шаблон по образцу ХХС.
 */
public final class TzTemplateStore {

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    private final File file;

    public TzTemplateStore() {
        this(new File(AppPaths.dataDir(), "tz-templates.json"));
    }

    public TzTemplateStore(File file) {
        this.file = file;
    }

    /** Все шаблоны; всегда хотя бы один (встроенный). */
    public List<TzTemplate> load() {
        List<TzTemplate> list = new ArrayList<>();
        if (file.isFile()) {
            try {
                list.addAll(MAPPER.readValue(file, new TypeReference<List<TzTemplate>>() {
                }));
            } catch (IOException | RuntimeException e) {
                list.clear(); // повреждённый файл — как будто его нет; перезапишется при сохранении
            }
        }
        if (list.isEmpty()) {
            list.add(TzTemplate.defaultTemplate());
        }
        return list;
    }

    public void save(List<TzTemplate> templates) throws IOException {
        File dir = file.getParentFile();
        if (dir != null && !dir.isDirectory() && !dir.mkdirs()) {
            throw new IOException(UiText.get("sceneMediaUi", "briefStore.noDirectory", dir));
        }
        File tmp = new File(file.getPath() + ".tmp");
        MAPPER.writerWithDefaultPrettyPrinter().writeValue(tmp, templates);
        java.nio.file.Files.move(tmp.toPath(), file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }
}
