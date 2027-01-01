package com.example.iptvtv

import org.junit.Assert.*
import org.junit.Test

class TextLangTest {
    @Test fun `each language by its small words`() {
        assertEquals("de", TextLang.of("Ein junger Arzt kommt in das Dorf und muss sich mit den Bewohnern anfreunden. Doch nicht alle wollen ihn."))
        assertEquals("nl", TextLang.of("Een jonge arts komt naar het dorp en moet vrienden maken met de bewoners. Maar niet iedereen wil hem."))
        assertEquals("en", TextLang.of("A young doctor comes to the village and has to make friends with the people. But not everyone wants him."))
        assertEquals("fr", TextLang.of("Un jeune médecin arrive dans le village et se lie avec les habitants. Mais tous ne veulent pas de lui."))
        assertEquals("es", TextLang.of("Un joven médico llega al pueblo y se hace amigo de los vecinos. Pero no todos lo quieren en la zona."))
        assertEquals("pt", TextLang.of("Um jovem médico chega à aldeia e faz amigos com os vizinhos. Mas nem todos o querem na zona."))
    }
    @Test fun `short or unclear, no guess`() {
        assertNull(TextLang.of(""))
        assertNull(TextLang.of("Tagesschau"))
        assertNull(TextLang.of("Live aus Berlin"))
        assertNull(TextLang.of("Bayern München Borussia Dortmund Bundesliga"))
    }
    @Test fun `an English text on a German channel stays as it is`() =
        assertEquals("en", TextLang.of("The detectives are in Berlin, where the killer was last seen at Alexanderplatz."))
}
