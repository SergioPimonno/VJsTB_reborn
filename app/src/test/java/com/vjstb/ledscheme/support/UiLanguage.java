package com.vjstb.ledscheme.support;

import com.vjstb.ledscheme.i18n.UiText;
import java.lang.annotation.ElementType;
import java.lang.annotation.Inherited;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.ExtensionContext;

/** Explicit locale for assertions on translated text; never changes the next test's locale. */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Inherited
@ExtendWith(UiLanguage.Scope.class)
public @interface UiLanguage {
    String value();

    final class Scope implements BeforeEachCallback, AfterEachCallback {
        private static final ExtensionContext.Namespace KEY = ExtensionContext.Namespace.create(UiLanguage.class);

        @Override public void beforeEach(ExtensionContext context) {
            context.getStore(KEY).put("previous", UiText.locale().getLanguage());
            UiText.initialize(context.getRequiredTestClass().getAnnotation(UiLanguage.class).value());
        }

        @Override public void afterEach(ExtensionContext context) {
            String previous = context.getStore(KEY).remove("previous", String.class);
            if (previous != null) UiText.initialize(previous);
        }
    }
}
