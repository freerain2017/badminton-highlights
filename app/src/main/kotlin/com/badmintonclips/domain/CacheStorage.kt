package com.badmintonclips.domain

/** 缓存存储抽象，便于测试注入内存实现，也便于切换 Room/DataStore。 */
interface CacheStorage {
    fun read(key: String): String?
    fun write(key: String, content: String)
    fun delete(key: String)
}
