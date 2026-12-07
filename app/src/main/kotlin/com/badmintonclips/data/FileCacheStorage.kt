package com.badmintonclips.data

import com.badmintonclips.domain.CacheStorage
import java.io.File

/** CacheStorage 的文件系统实现，放在 data 层，路径由外部注入。 */
class FileCacheStorage(private val directory: File) : CacheStorage {
    override fun read(key: String): String? {
        val file = File(directory, "$key.cache")
        return if (file.exists()) file.readText(Charsets.UTF_8) else null
    }

    override fun write(key: String, content: String) {
        directory.mkdirs()
        File(directory, "$key.cache").writeText(content, Charsets.UTF_8)
    }

    override fun delete(key: String) {
        File(directory, "$key.cache").delete()
    }
}
