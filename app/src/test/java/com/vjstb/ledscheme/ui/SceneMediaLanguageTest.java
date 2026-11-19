package com.vjstb.ledscheme.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.model.ContentFit;
import com.vjstb.ledscheme.model.TzTemplate;
import com.vjstb.ledscheme.service.tz.TzTemplateStore;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Isolated;

/** Settings can load enums before language selection. Saved brief text can match a built-in label verbatim. */
@Isolated
class SceneMediaLanguageTest {
    @Test
    void englishLabelsAndNewBriefPreserveSavedRussianTemplate(@TempDir Path dir) throws Exception {
        String previous = UiText.locale().getLanguage();
        try {
            UiText.initialize("ru");
            assertEquals("Вписать", ContentFit.FIT.getLabel());
            TzTemplate original = TzTemplate.defaultTemplate();
            original.setName("Маска экрана");
            original.getBlocks().get(0).setTitle("Экран {project} — O'Brien");
            var file = dir.resolve("brief.json").toFile();
            var store = new TzTemplateStore(file);
            store.save(List.of(original));
            var json = new ObjectMapper();
            var before = json.readTree(file);

            UiText.initialize("en");
            assertEquals("Fit", ContentFit.FIT.getLabel());
            assertEquals("Video content production brief", TzTemplate.defaultTemplate().getBlocks().get(0).getTitle());
            assertEquals("Delete template “Маска экрана”?", UiText.get("sceneMediaUi", "brief.deletePrompt", original.getName()));
            store.save(store.load());
            assertEquals(before, json.readTree(file));
        } finally {
            UiText.initialize(previous);
        }
    }
}
