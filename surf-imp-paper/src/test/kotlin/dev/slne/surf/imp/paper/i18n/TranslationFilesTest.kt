package dev.slne.surf.imp.paper.i18n

import dev.slne.surf.core.i18n.TranslationFiles
import kotlin.test.Test
import kotlin.test.assertEquals

/** Checks the plugin's translation files the same way surf-core checks its own. */
class TranslationFilesTest {

    @Test
    fun `translation files are valid`() {
        assertEquals(emptyList(), TranslationFiles.problems(listOf(TRANSLATION_NAMESPACE), javaClass.classLoader))
    }
}
