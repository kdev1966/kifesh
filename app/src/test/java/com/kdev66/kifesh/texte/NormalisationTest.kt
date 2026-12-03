package com.kdev66.kifesh.texte

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Rejoue les cas générés par le seeder (`kifesh-cas-normalisation`) : seeder et app doivent être identiques. */
class NormalisationTest {

    private val cas = Json.parseToJsonElement(
        checkNotNull(javaClass.getResource("/normalisation/cas.json")) { "cas.json absent" }.readText(),
    ).jsonArray.map { it.jsonObject }

    private fun verifier(champ: String, calcul: (String) -> Any) {
        val ecarts = cas.mapNotNull { c ->
            val entree = c.getValue("entree").jsonPrimitive.content
            val attendu: Any = c.getValue(champ).let { v ->
                if (champ == "variantes") v.jsonArray.map { it.jsonPrimitive.content } else v.jsonPrimitive.content
            }
            val obtenu = calcul(entree)
            if (obtenu == attendu) null else "« $entree » : attendu $attendu, obtenu $obtenu"
        }
        assertTrue("$champ : ${ecarts.size} écarts\n" + ecarts.joinToString("\n"), ecarts.isEmpty())
    }

    @Test fun `il y a des cas`() = assertTrue(cas.size > 100)

    @Test fun arabe() = verifier("arabe", Normalisation::normaliserArabe)

    @Test fun francais() = verifier("francais", Normalisation::normaliserFrancais)

    @Test fun `vers l'arabe`() = verifier("vers_arabe", Normalisation::versArabe)

    @Test fun variantes() = verifier("variantes", Normalisation::variantesQuestion)

    @Test fun fts() = verifier("fts", Normalisation::texteFts)

    @Test fun `le dialecte est conservé`() = assertEquals("برشا ڥيلا", Normalisation.normaliserArabe("برشا ڥيلا"))

    @Test fun `le g tunisien est ramené à qaf`() = assertEquals("الكارت قريز", Normalisation.normaliserArabe("الكارت ڨريز"))
}
