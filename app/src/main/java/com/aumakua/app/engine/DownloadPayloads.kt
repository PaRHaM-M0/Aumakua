package com.aumakua.app.engine

import java.io.File
import java.util.UUID

/** Large job payloads live in private persistent files, not WorkManager Data or a Room
 * CursorWindow. The task stores a small versioned reference; legacy inline JSON still works. */
object DownloadPayloads {
    private const val PREFIX = "aumakua-payload-v1:"
    fun save(directory: File, json: String): String {
        check(directory.isDirectory || directory.mkdirs())
        val name = UUID.randomUUID().toString() + ".json"
        val temp = File(directory, "$name.tmp")
        val target = File(directory, name)
        try {
            temp.outputStream().use { stream ->
                stream.write(json.toByteArray(Charsets.UTF_8))
                stream.fd.sync()
            }
            check(temp.renameTo(target))
        } finally { temp.delete() }
        return PREFIX + name
    }
    fun referenceName(value: String?): String? = value?.takeIf { it.startsWith(PREFIX) }
        ?.removePrefix(PREFIX)?.takeIf { Regex("[0-9a-f-]{36}\\.json").matches(it) }
    fun delete(directory: File, value: String?) {
        referenceName(value)?.let { File(directory, it).delete() }
    }
    fun read(directory: File, value: String): String {
        if (!value.startsWith(PREFIX)) return value
        val name = value.removePrefix(PREFIX)
        require(Regex("[0-9a-f-]{36}\\.json").matches(name))
        return File(directory, name).readText(Charsets.UTF_8)
    }
}
