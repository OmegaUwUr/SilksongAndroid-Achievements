package dev.silksong.launcher

import org.junit.Assert.assertEquals
import org.junit.Test

class PackageCompilerTest {

    private fun names(vararg names: String) = names.joinToString("\u0000", prefix = "\u0000", postfix = "\u0000").toByteArray()

    @Test
    fun `the game's newer achievement members are found by name`() {
        assertEquals(
            listOf("GAME_CAN_RESET_ACHIEVEMENTS"),
            PackageCompiler.gameDefines(names("get_UserId", "get_CanResetAchievements", "Update")),
        )
    }

    @Test
    fun `a game without them gets no define`() {
        assertEquals(emptyList<String>(), PackageCompiler.gameDefines(names("ResetAchievements", "get_UserId")))
        assertEquals(emptyList<String>(), PackageCompiler.gameDefines(names("get_CanResetAchievementsNow")))
    }
}
