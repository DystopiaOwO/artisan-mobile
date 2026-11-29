package uk.dystopiaowo.artisanmobile.ui

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UiCopyContractTest {
    @Test
    fun mainUiDoesNotExposeImplementationNotes() {
        val sourceRoot = listOf(
            File("src/main/java/uk/dystopiaowo/artisanmobile/ui"),
            File("app/src/main/java/uk/dystopiaowo/artisanmobile/ui"),
        ).firstOrNull(File::isDirectory)
            ?: error("Cannot locate the UI source directory")

        val activityFile = listOf(
            File("src/main/java/uk/dystopiaowo/artisanmobile/ArtisanAppActivity.kt"),
            File("app/src/main/java/uk/dystopiaowo/artisanmobile/ArtisanAppActivity.kt"),
        ).firstOrNull(File::isFile)
        val sourceFiles = sourceRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .toList() + listOfNotNull(activityFile)
        val source = sourceFiles.joinToString("\n") { it.readText() }

        forbiddenCopy.forEach { phrase ->
            assertFalse(
                "Implementation note '$phrase' must not be user-facing UI copy",
                source.contains(phrase),
            )
        }
    }

    @Test
    fun dryEndTemperatureBelongsToProfileSettingsNotRoastPrep() {
        val profileSource = File(
            "app/src/main/java/uk/dystopiaowo/artisanmobile/ui/profile/ProfileScreen.kt",
        ).takeIf(File::isFile)?.readText()
            ?: File("src/main/java/uk/dystopiaowo/artisanmobile/ui/profile/ProfileScreen.kt").readText()
        val appSource = File(
            "app/src/main/java/uk/dystopiaowo/artisanmobile/ui/app/ArtisanAppScreens.kt",
        ).takeIf(File::isFile)?.readText()
            ?: File("src/main/java/uk/dystopiaowo/artisanmobile/ui/app/ArtisanAppScreens.kt").readText()

        assertTrue(profileSource.contains("脫水結束溫度"))
        assertFalse(appSource.contains("脫水結束溫度"))
    }

    private companion object {
        val forbiddenCopy = listOf(
            "supportingText",
            "sample timeline",
            "session timebase",
            "不會自動產生或上傳",
            "第三層資料",
            "第二層資料",
            "主選單只保留工作入口",
            "收到資料後會在此更新曲線",
            "Session 狀態",
            "本機 Session",
            "未完成 Session",
            "RUNNING Session",
            "SQLite 保存",
            "Session 的 mapping",
            "Profile：",
            "Elapsed",
            "Raw：",
            "Channel mapping",
            "二爆結束",
        )
    }
}
