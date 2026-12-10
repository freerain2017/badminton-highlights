package com.badmintonclips.res

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test
import java.io.File
import java.io.RandomAccessFile

/** 方向一「击球瞬间」启动图标资源的结构约束：分层、安全区、配色、密度与 Manifest 接入。 */
class LauncherIconResourcesTest {

    private fun res(path: String): File =
        listOf(File("src/main/res", path), File("app/src/main/res", path)).first(File::exists)

    private fun manifest(): File =
        listOf(File("src/main/AndroidManifest.xml"), File("app/src/main/AndroidManifest.xml")).first(File::exists)

    private fun pathCoordinates(pathData: String): List<Double> {
        val tokens = Regex("([MmLlAaZz])|(-?\\d+(?:\\.\\d+)?)")
            .findAll(pathData).map { it.value }.toList()
        val result = mutableListOf<Double>()
        var command = ""
        var pending = mutableListOf<Double>()
        fun flush() {
            when (command) {
                "M", "L" -> result.addAll(pending)
                "A" -> pending.chunked(7).forEach { result.addAll(it.takeLast(2)) }
            }
            pending = mutableListOf()
        }
        tokens.forEach { token ->
            if (token.length == 1 && token[0].isLetter()) {
                flush()
                command = token
            } else {
                pending.add(token.toDouble())
            }
        }
        flush()
        return result
    }

    @Test
    fun adaptiveIconsDeclareBothLayers() {
        listOf("ic_launcher.xml", "ic_launcher_round.xml").forEach { name ->
            val content = res("mipmap-anydpi-v26/$name").readText()
            assertThat(content).contains("<adaptive-icon")
            assertThat(content).contains("@drawable/ic_launcher_background")
            assertThat(content).contains("@drawable/ic_launcher_foreground")
        }
    }

    @Test
    fun layersUse108dpAdaptiveCanvas() {
        listOf("ic_launcher_foreground.xml", "ic_launcher_background.xml").forEach { name ->
            val content = res("drawable/$name").readText()
            assertThat(content).contains("android:width=\"108dp\"")
            assertThat(content).contains("android:height=\"108dp\"")
            assertThat(content).contains("android:viewportWidth=\"108\"")
            assertThat(content).contains("android:viewportHeight=\"108\"")
        }
    }

    @Test
    fun foregroundArtworkStaysInsideSafeZone() {
        val content = res("drawable/ic_launcher_foreground.xml").readText()
        val paths = Regex("android:pathData=\"([^\"]+)\"").findAll(content).map { it.groupValues[1] }.toList()
        assertThat(paths).hasSize(3)
        val coordinates = paths.flatMap(::pathCoordinates)
        assertThat(coordinates).isNotEmpty()
        coordinates.forEach { coordinate ->
            assertThat(coordinate).isAtLeast(21.0)
            assertThat(coordinate).isAtMost(87.0)
        }
    }

    @Test
    fun shuttlecockHasSkirtAndHeadInsteadOfPlainDot() {
        val content = res("drawable/ic_launcher_foreground.xml").readText()
        val paths = Regex("android:pathData=\"([^\"]+)\"").findAll(content).map { it.groupValues[1] }.toList()
        val shuttlecock = paths[2]
        assertThat(shuttlecock.count { it == 'L' }).isAtLeast(3)
        assertThat(shuttlecock.count { it == 'A' }).isAtLeast(2)
    }

    @Test
    fun colorsFollowApprovedDirectionOnePalette() {
        assertThat(res("drawable/ic_launcher_background.xml").readText()).contains("#0E2A24")
        assertThat(res("drawable/ic_launcher_foreground.xml").readText()).contains("#C8FF4D")
    }

    private fun pngSize(file: File): Pair<Int, Int> = RandomAccessFile(file, "r").use { input ->
        val header = ByteArray(24)
        input.readFully(header)
        val pngSignature = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        assertThat(header.copyOf(8)).isEqualTo(pngSignature)
        val width = ((header[16].toInt() and 0xFF) shl 24) or
            ((header[17].toInt() and 0xFF) shl 16) or
            ((header[18].toInt() and 0xFF) shl 8) or
            (header[19].toInt() and 0xFF)
        val height = ((header[20].toInt() and 0xFF) shl 24) or
            ((header[21].toInt() and 0xFF) shl 16) or
            ((header[22].toInt() and 0xFF) shl 8) or
            (header[23].toInt() and 0xFF)
        width to height
    }

    @Test
    fun legacyPngsCoverAllDensities() {
        val sizes = mapOf("mdpi" to 48, "hdpi" to 72, "xhdpi" to 96, "xxhdpi" to 144, "xxxhdpi" to 192)
        sizes.forEach { (density, size) ->
            listOf("ic_launcher.png", "ic_launcher_round.png").forEach { name ->
                val (width, height) = pngSize(res("mipmap-$density/$name"))
                assertThat(width).isEqualTo(size)
                assertThat(height).isEqualTo(size)
            }
        }
    }

    @Test
    fun manifestDeclaresLauncherIcons() {
        val content = manifest().readText()
        assertThat(content).contains("android:icon=\"@mipmap/ic_launcher\"")
        assertThat(content).contains("android:roundIcon=\"@mipmap/ic_launcher_round\"")
    }
}
