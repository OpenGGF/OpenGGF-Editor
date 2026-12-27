package com.openggf.i18n;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.MissingNode;
import com.ibm.icu.util.ULocale;
import com.openggf.graphics.text.HostTextContext;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Shows a language as it will look once draft wording is in its catalogue, so layouts can be judged before
 * translators publish. Drafts are flat id-to-text JSON, {@code <-Dopenggf.editor.drafts>/<tag>.json}. A language
 * without a catalogue, such as Hebrew, shows its drafts over English.
 */
public final class DraftLanguage {
    private DraftLanguage() { }

    /** The languages of the picture proofs: long words, other scripts, and two that read right to left. */
    public static final List<String> PROOFS = List.of("de", "ru", "ja", "hi", "ar", "he");

    public static void select(String tag) throws IOException {
        UiMessages.selectLanguage(tag);
        String folder = System.getProperty("openggf.editor.drafts", "");
        Path drafts = Path.of(folder, tag + ".json");
        if (folder.isEmpty() || !Files.isRegularFile(drafts)) return;
        LocaleView published = UiMessages.current();
        Locale locale = Locale.forLanguageTag(tag);
        try {
            var messagesField = LocaleView.class.getDeclaredField("messages");
            messagesField.setAccessible(true);
            @SuppressWarnings("unchecked")
            var messages = new HashMap<>((Map<String, CatalogPattern>) messagesField.get(published));
            for (var entry : new ObjectMapper().readTree(Files.readString(drafts)).properties()) {
                var known = messages.get(entry.getKey());
                if (known != null) messages.put(entry.getKey(), new CatalogPattern(entry.getValue().asText(),
                        MissingNode.getInstance(), ULocale.forLocale(locale), known.arguments()));
            }
            var active = UiMessages.class.getDeclaredField("active");
            active.setAccessible(true);
            active.set(null, new LocaleView(locale, published.revision() + 1, messages));
            HostTextContext.activate(locale);
        } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
    }

    /** Back to English, whatever was selected. */
    public static void restore() {
        UiMessages.selectLanguage("de");
        UiMessages.selectLanguage("en");
    }
}
