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

    fun uniqueSlug(name: String, usedSlugs: Set<String>): String {
        val base = slugify(name)
        if (base !in usedSlugs) return base
        var suffix = 2
        while (true) {
            val ending = "-$suffix"
            val candidate = base.take(56 - ending.length).trimEnd('-') + ending
            if (candidate !in usedSlugs) return candidate
            suffix++
        }
    }

    fun workerName(slug: String): String = (PREFIX + slug).take(63).trim('-')

    fun publicUrl(workerName: String): String =
        "https://$workerName.$ACCOUNT_SUBDOMAIN.workers.dev"
}