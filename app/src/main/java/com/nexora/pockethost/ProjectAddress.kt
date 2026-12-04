package com.nexora.pockethost

import java.text.Normalizer

object ProjectAddress {
    const val ACCOUNT_SUBDOMAIN = "marcjjbeltran08"
    private const val PREFIX = "nexora-"

    fun slugify(value: String): String {
        val normalized = Normalizer.normalize(value, Normalizer.Form.NFD)
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
            .lowercase()
        return normalized
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
            .take(56)
            .trim('-')
            .ifBlank { "sitio-web" }
    }

    fun uniqueSlug(name: String, usedSlugs: Set<String>, uniqueSuffix: String): String {
        val suffix = uniqueSuffix.lowercase().filter { it.isLetterOrDigit() }.take(6).ifBlank { "site" }
        val ending = "-$suffix"
        val base = slugify(name).take(56 - ending.length).trimEnd('-')
        var candidate = base + ending
        var counter = 2
        while (candidate in usedSlugs) {
            val extra = "-$counter"
            candidate = base.take(56 - ending.length - extra.length).trimEnd('-') + ending + extra
            counter++
        }
        return candidate
    }

    fun workerName(slug: String): String = (PREFIX + slug).take(63).trim('-')

    fun publicUrl(workerName: String): String =
        "https://$workerName.$ACCOUNT_SUBDOMAIN.workers.dev"
}