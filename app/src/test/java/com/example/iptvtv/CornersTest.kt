package com.example.iptvtv

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

class CornersTest {
    // Un fichier qui importerait les formes d'Android garderait des coins ronds dans le thème Neon.
    @Test fun `every shape goes through Corners`() {
        val dir = listOf("src/main/java/com/example/iptvtv", "app/src/main/java/com/example/iptvtv").map { File(it) }.first { it.isDirectory }
        val bad = dir.listFiles()!!.filter { it.name != "Corners.kt" && it.readText().contains("foundation.shape.") }.map { it.name }
        assertEquals(emptyList<String>(), bad)
    }
}
