package com.vjstb.ledscheme.settings;

import com.vjstb.ledscheme.i18n.UiText;
import java.awt.event.KeyEvent;

/**
 * Реестр переназначаемых действий (горячих клавиш) — id для хранения в
 * {@link UserProfile#getKeyBindings()}, подпись для UI и биндинг по умолчанию
 * (совпадает с прежним жёстко заданным поведением, чтобы для всех, кто ничего
 * не переназначал, ничего не изменилось).
 */
public enum HotkeyAction {
    UNDO("undo", "hotkey.undo", KeyCombo.ofKey(KeyEvent.VK_Z, true, false, false)),
    REDO("redo", "hotkey.redo", KeyCombo.ofKey(KeyEvent.VK_Y, true, false, false)),
    FINISH_CHAIN("finishChain", "hotkey.finish", KeyCombo.ofKey(KeyEvent.VK_ESCAPE, false, false, false)),
    MOVE_UP("moveUp", "hotkey.up", KeyCombo.ofKey(KeyEvent.VK_UP, false, false, false)),
    MOVE_DOWN("moveDown", "hotkey.down", KeyCombo.ofKey(KeyEvent.VK_DOWN, false, false, false)),
    MOVE_LEFT("moveLeft", "hotkey.left", KeyCombo.ofKey(KeyEvent.VK_LEFT, false, false, false)),
    MOVE_RIGHT("moveRight", "hotkey.right", KeyCombo.ofKey(KeyEvent.VK_RIGHT, false, false, false)),
    TOGGLE_HIDDEN("toggleHidden", "hotkey.hide",
            KeyCombo.ofKey(KeyEvent.VK_DELETE, false, false, false)),
    TOGGLE_SCHEMA_INTERACTION("toggleSchemaInteraction",
            "hotkey.diagram",
            KeyCombo.ofKey(KeyEvent.VK_SPACE, false, false, false)),
    TOGGLE_STRUCTURE_MODE("toggleStructureMode",
            "hotkey.structure",
            KeyCombo.ofKey(KeyEvent.VK_SPACE, false, false, false));

    private final String id;
    private final String labelKey;
    private final KeyCombo defaultCombo;

    HotkeyAction(String id, String labelKey, KeyCombo defaultCombo) {
        this.id = id;
        this.labelKey = labelKey;
        this.defaultCombo = defaultCombo;
    }

    public String getId() {
        return id;
    }

    public String getLabel() {
        return UiText.get("keyBindings", labelKey);
    }

    public KeyCombo getDefaultCombo() {
        return defaultCombo;
    }

    public static HotkeyAction byId(String id) {
        for (HotkeyAction a : values()) {
            if (a.id.equals(id)) {
                return a;
            }
        }
        return null;
    }
}
