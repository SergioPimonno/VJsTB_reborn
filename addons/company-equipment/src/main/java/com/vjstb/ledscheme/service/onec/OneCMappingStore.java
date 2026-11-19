package com.vjstb.ledscheme.service.onec;

import static com.vjstb.ledscheme.equipment.EquipmentText.tr;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import static com.vjstb.ledscheme.service.onec.OneCProtocol.*;

/**
 * Локальные соответствия отделены от файлов проекта и привязаны к baseId.
 * Запись заменяет файл атомарно; повреждённый файл сначала сообщается пользователю,
 * а не молча затирается пустой картой. Адреса и учётные данные здесь не хранятся.
 */
public final class OneCMappingStore {
    private static final Object LOCK = new Object();
    private final Path path;

    private record Document(int formatVersion, Map<String, Map<String, ItemRef>> bases) { }

    public OneCMappingStore(Path path) {
        this.path = path.toAbsolutePath().normalize();
    }

    public static Path defaultPath() {
        return Path.of(System.getProperty("user.home"), ".led-scheme", "onec", "mappings.json");
    }

    public Map<String, ItemRef> load(String baseId) throws IOException {
        uuid(baseId, tr("mapping.databaseId"));
        synchronized (LOCK) {
            return new LinkedHashMap<>(read().bases().getOrDefault(baseId.toLowerCase(Locale.ROOT), Map.of()));
        }
    }

    public void save(String baseId, Map<String, ItemRef> mappings) throws IOException {
        uuid(baseId, tr("mapping.databaseId"));
        validateMappings(mappings);
        synchronized (LOCK) {
            Map<String, Map<String, ItemRef>> bases = new LinkedHashMap<>(read().bases());
            bases.put(baseId.toLowerCase(Locale.ROOT), new LinkedHashMap<>(mappings));
            Files.createDirectories(path.getParent());
            Path temp = Files.createTempFile(path.getParent(), "mappings-", ".tmp");
            try {
                OneCJson.MAPPER.writerWithDefaultPrettyPrinter().writeValue(temp.toFile(), new Document(1, bases));
                try {
                    Files.move(temp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } catch (AtomicMoveNotSupportedException ex) {
                    Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(temp);
            }
        }
    }

    private Document read() throws IOException {
        if (!Files.exists(path)) return new Document(1, new LinkedHashMap<>());
        if (Files.size(path) > 8 * 1024 * 1024) throw new IOException(tr("mapping.fileTooLarge"));
        try {
            Document doc = OneCJson.MAPPER.readValue(path.toFile(), Document.class);
            require(doc != null && doc.formatVersion() == 1 && doc.bases() != null, tr("mapping.format"));
            Map<String, Map<String, ItemRef>> canonical = new LinkedHashMap<>();
            for (Map.Entry<String, Map<String, ItemRef>> entry : doc.bases().entrySet()) {
                uuid(entry.getKey(), tr("mapping.fileDatabaseId"));
                validateMappings(entry.getValue());
                // Ранние карты сохраняли UUID дословно. Объединяем регистровые
                // варианты без потери непересекающихся соответствий; при споре
                // не угадываем выбор инженера и не перезаписываем исходный файл.
                Map<String, ItemRef> merged = canonical.computeIfAbsent(
                        entry.getKey().toLowerCase(Locale.ROOT), ignored -> new LinkedHashMap<>());
                for (Map.Entry<String, ItemRef> mapping : entry.getValue().entrySet()) {
                    ItemRef previous = merged.putIfAbsent(mapping.getKey(), mapping.getValue());
                    require(previous == null || previous.equals(mapping.getValue()),
                            tr("mapping.conflictingKey", mapping.getKey()));
                }
            }
            return new Document(doc.formatVersion(), canonical);
        } catch (IllegalArgumentException ex) {
            throw new IOException(tr("mapping.readError", ex.getMessage()), ex);
        }
    }

    private static void validateMappings(Map<String, ItemRef> mappings) {
        require(mappings != null, tr("mapping.empty"));
        for (Map.Entry<String, ItemRef> entry : mappings.entrySet()) {
            nonblank(entry.getKey(), tr("mapping.itemKey"));
            validateRef(entry.getValue());
        }
    }
}
