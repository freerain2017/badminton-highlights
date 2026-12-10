package com.badmintonclips.data

import com.badmintonclips.domain.CacheStorage
import java.io.File
import java.security.MessageDigest

/**
 * CacheStorage 的文件系统实现，放在 data 层，路径由外部注入。
 * key 通常是视频绝对路径，直接拼进文件名会产生嵌套路径甚至越出缓存目录，
 * 因此统一哈希成安全文件名。
 */
class FileCacheStorage(private val directory: File) : CacheStorage {
    override fun read(key: String): String? {
        val file = fileFor(key)
        return if (file.exists()) file.readText(Charsets.UTF_8) else null
    }

    override fun write(key: String, content: String) {
        directory.mkdirs()
        val target = fileFor(key)
        // 先写临时文件再替换：避免写一半崩溃或并发读时读到手半截内容。
        val temp = File(directory, "${target.name}.tmp")
        temp.writeText(content, Charsets.UTF_8)
        if (!temp.renameTo(target)) {
            // Windows 等不允许覆盖已存在文件的文件系统回退为先删后改名。
            target.delete()
            temp.renameTo(target)
        }
    }

    override fun delete(key: String) {
        fileFor(key).delete()
    }

    private fun fileFor(key: String): File {
        val digest = MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8))
        val name = digest.joinToString("") { "%02x".format(it) }
        return File(directory, "$name.cache")
    }
}
