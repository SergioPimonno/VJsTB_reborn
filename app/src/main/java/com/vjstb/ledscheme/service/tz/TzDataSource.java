package com.vjstb.ledscheme.service.tz;

import com.vjstb.ledscheme.model.TzBlock;

import java.awt.image.BufferedImage;
import java.util.List;

/**
 * Откуда {@link TzDocumentBuilder} берёт данные сцены. Интерфейс отделяет сборку документа от {@code AppModel}/Swing:
 * сборщик тестируется на заготовленных данных, боевая реализация — {@link SceneTzDataSource}.
 */
public interface TzDataSource {

    /** Объект сцены для строки таблицы или картинки. {@code surfaceName} — имя для файлов (по умолчанию = имя). */
    record Item(String id, String name, String surfaceName, int widthPx, int heightPx, String notes) {
    }

    /** Объекты источника в порядке показа в приложении. */
    List<Item> items(TzBlock.Source source);

    /** Маска объекта, уменьшенная до {@code maxSide} px по большей стороне; {@code null} — нечего рисовать. */
    BufferedImage mask(TzBlock.Source source, Item item, int maxSide);

    /** Сводная раскладка всех канвасов одним листом; {@code null} — канвасов нет. */
    BufferedImage canvasPlan(int maxSide);

    /** Кадр 3D-сцены 16:9 шириной {@code widthPx}; {@code null} — 3D недоступно (причина — в {@link #warnings()}). */
    default BufferedImage preview3d(String cameraName, boolean content, double timeSec, int widthPx) {
        return null;
    }

    /** Замечания, накопленные при сборке (например, «3D-превью недоступно»); для строки состояния редактора. */
    default List<String> warnings() {
        return List.of();
    }

    /** Значения встроенных переменных ({@code project}, {@code scene}, {@code date}). */
    java.util.Map<String, String> builtinVariables();
}
