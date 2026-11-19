package com.vjstb.ledscheme.service;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.model.NetworkDeviceCategory;
import com.vjstb.ledscheme.model.NetworkDevicePlacement;
import com.vjstb.ledscheme.model.NetworkDeviceType;
import com.vjstb.ledscheme.model.SchemaNode;

/**
 * Резолв "живого" отображаемого имени {@link NetworkDevicePlacement} (запрос
 * пользователя/своя пометка > имя связанного узла общей схемы > имя
 * каталожного типа > заглушка) — общая логика для {@code
 * ui.NetworkCanvasPanel} (подпись блока на канвасе) и {@code
 * ui.NetworkAddressTableDialog} (столбец "Устройство" общей таблицы
 * адресов). Вынесено сюда ИЗ {@code NetworkCanvasPanel}, где было
 * приватным, — второй потребитель появился с адресной таблицей, дублировать
 * такую логику (три источника имени, приоритет между ними) в двух местах
 * рискованно: правка в одном легко разойдётся с другим.
 */
public final class NetworkDeviceLabels {

    private NetworkDeviceLabels() {
    }

    public static String categoryLabel(NetworkDeviceCategory category) {
        return category == null ? "" : UiText.get("networkService", "category." + category.name());
    }

    /** {@code null}-scene (ничего не выбрано) обрабатывается так же, как
     *  ненайденный узел — резолв просто переходит к следующему источнику. */
    public static String resolveLabel(NetworkDevicePlacement p, AppModel model) {
        return resolveLabel(p,model.getCurrentScene(),model.getWorkspace());
    }

    /** Explicit scene for API reads without changing the engineer's selection. */
    public static String resolveLabel(NetworkDevicePlacement p, com.vjstb.ledscheme.model.Scene scene, com.vjstb.ledscheme.model.Workspace workspace) {
        if (p.getCustomLabel() != null && !p.getCustomLabel().isBlank()) {
            return p.getCustomLabel();
        }
        if (p.getLinkedSchemaNodeId() != null) {
            SchemaNode node = findSchemaNode(p.getLinkedSchemaNodeId(), scene);
            if (node != null) {
                return node.getLabel();
            }
        }
        if (p.getDeviceTypeId() != null) {
            NetworkDeviceType type = workspace.networkDeviceTypeById(p.getDeviceTypeId());
            if (type != null) {
                return type.getName();
            }
        }
        return UiText.get("networkService", "fallbackDevice");
    }

    /** Узел ищется по id во ВСЕХ схемах сцены ({@code Scene#getSchemaNodes()} — плоский
     *  список узлов всех листов, id уникальны): блок менеджера сети может быть связан с
     *  узлом схемы сигнала, которая сейчас не открыта (несколько схем на сцену, запрос
     *  2026-09-30). Если схему удалили вместе с узлом — {@code null}, и подпись берётся
     *  из следующих источников (см. {@link #resolveLabel}), а не падает. */
    private static SchemaNode findSchemaNode(String id, com.vjstb.ledscheme.model.Scene scene) {
        if (scene == null) {
            return null;
        }
        for (SchemaNode n : scene.getSchemaNodes()) {
            if (n.getId().equals(id)) {
                return n;
            }
        }
        return null;
    }
}
