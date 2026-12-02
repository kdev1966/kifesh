package com.kdev66.kifesh.llm

import org.junit.Assert.assertEquals
import org.junit.Test

class ConsignesTest {
    @Test
    fun `fiche avec titre`() {
        assertEquals(
            "title: جواز السفر | text: وزارة الداخلية",
            Consignes.fiche(" جواز السفر ", "وزارة الداخلية\n"),
        )
    }

    @Test
    fun `fiche sans titre`() {
        assertEquals("title: none | text: نص", Consignes.fiche("  ", "نص"))
    }

    @Test
    fun question() {
        assertEquals("task: search result | query: kifesh nkharej passeport", Consignes.question(" kifesh nkharej passeport "))
    }
}
