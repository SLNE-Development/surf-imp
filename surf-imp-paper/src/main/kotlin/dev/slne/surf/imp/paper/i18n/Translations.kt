package dev.slne.surf.imp.paper.i18n

import dev.slne.surf.core.api.i18n.SurfTranslationsApi
import dev.slne.surf.core.api.i18n.TranslationRegistration
import net.kyori.adventure.audience.Audience
import net.kyori.adventure.text.Component
import org.slf4j.Logger

// The plugin's texts live in src/main/resources/i18n/imp/{de,en}.yml and are rendered through surf-core's
// plugin i18n API in the language of each receiver.

/** The namespace of this plugin's texts: the folder `i18n/imp` and the first part of every key. */
const val TRANSLATION_NAMESPACE = "imp"

/** Makes the texts of [TRANSLATION_NAMESPACE] available; call once when the plugin loads. */
fun registerTranslations(classLoader: ClassLoader, logger: Logger) {
    when (val result = SurfTranslationsApi.registerTranslations(TRANSLATION_NAMESPACE, classLoader)) {
        is TranslationRegistration.Registered -> result.warnings.forEach { logger.warn("Translation problem: {}", it) }
        else -> logger.error("Translations of {} not registered: {}", TRANSLATION_NAMESPACE, result)
    }
}

/** The language this receiver reads ("de" / "en"); German for the console. */
fun Audience.language(): String = SurfTranslationsApi.language(this)

/** The text of [key] in [language]. */
fun translate(language: String, key: String, vararg placeholders: Pair<String, Any?>): Component =
    SurfTranslationsApi.translate(language, key, *placeholders)

/** Sends the text of [key] in this receiver's language. */
fun Audience.sendTranslated(key: String, vararg placeholders: Pair<String, Any?>) =
    sendMessage(translate(language(), key, *placeholders))
