package com.aumakua.app.engine

/** Readable, stable, filesystem-safe names. Keep the real container extension. */
object ExternalFileNames {
    private fun clean(text: String, maximum: Int): String = text
        .replace(Regex("[\\p{Cntrl}/\\\\:*?\"<>|\\p{Cf}]"), " ")
        .replace(Regex("\\s+"), " ").trim(' ', '.', '_').take(maximum).trim()

    fun media(service: ServiceLinks.Service, item: ExternalMedia, index: Int, extension: String): String {
        require(extension.matches(Regex("[a-zA-Z0-9]{2,5}")))
        val owner = clean(item.owner, 24)
        val title = clean(item.title, 60)
        val id = clean(item.id, 24)
        return listOf(service.name.lowercase(java.util.Locale.ROOT), owner, title, id,
            "%02d".format(java.util.Locale.ROOT, index)).filter { it.isNotBlank() }.joinToString("_") + ".$extension"
    }
}
