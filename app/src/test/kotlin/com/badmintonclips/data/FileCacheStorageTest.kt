package com.badmintonclips.data

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test
import java.io.File

class FileCacheStorageTest {

    @Test
    fun `absolute path key is written inside cache directory`() {
        val directory = createTempDir(prefix = "file-cache-storage-")
        val storage = FileCacheStorage(directory)
        val key = "/data/user/0/com.badmintonclips/cache/input_123.mp4"

        storage.write(key, "payload")

        assertThat(storage.read(key)).isEqualTo("payload")
        val files = directory.walkTopDown().filter { it.isFile }.toList()
        assertThat(files).hasSize(1)
        assertThat(files.single().parentFile).isEqualTo(directory)
    }

    @Test
    fun `different keys do not collide`() {
        val directory = createTempDir(prefix = "file-cache-storage-")
        val storage = FileCacheStorage(directory)

        storage.write("/videos/a.mp4", "A")
        storage.write("/videos/b.mp4", "B")

        assertThat(storage.read("/videos/a.mp4")).isEqualTo("A")
        assertThat(storage.read("/videos/b.mp4")).isEqualTo("B")
        assertThat(directory.listFiles()?.size).isEqualTo(2)
    }

    private fun createTempDir(prefix: String): File =
        kotlin.io.path.createTempDirectory(prefix).toFile().also { it.deleteOnExit() }
}
