package com.nexora.pockethost

data class SiteProject(
    val id: String,
    val name: String,
    val port: Int,
    val createdAt: Long,
    val slug: String = ProjectAddress.slugify(name),
    val workerName: String = ProjectAddress.workerName(slug),
    val publicUrl: String = ProjectAddress.publicUrl(workerName),
    val published: Boolean = false
)